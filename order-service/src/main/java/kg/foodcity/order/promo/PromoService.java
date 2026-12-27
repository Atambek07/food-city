package kg.foodcity.order.promo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import kg.foodcity.order.audit.AuditService;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.order.DbLock;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.OrderStatus;
import kg.foodcity.order.order.OrderType;
import kg.foodcity.order.order.QuoteResult.VenueQuote;
import kg.foodcity.order.order.VenueOrdersCancelled;
import kg.foodcity.order.promo.dto.PromoRequest;
import kg.foodcity.order.promo.dto.PromoResponse;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Промокоды (ТЗ §6.8): CRUD админа, проверка и расчёт скидки для quote, списание при создании заказа и возврат
 * при отмене всего заказа (ТЗ §6.7 «баллы и промокод возвращаются»).
 */
@Service
public class PromoService {

    static final String FIELD = "promoCode";

    private final PromoRepository promos;
    private final OrderRepository orders;
    private final DbLock dbLock;
    private final EntityManager entityManager;
    private final Clock clock;

    private final AuditService audit;

    public PromoService(PromoRepository promos, OrderRepository orders, DbLock dbLock, EntityManager entityManager,
            Clock clock, AuditService audit) {
        this.audit = audit;
        this.promos = promos;
        this.orders = orders;
        this.dbLock = dbLock;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    /** Принятый промокод: что списать при создании заказа и какая скидка. */
    public record Applied(Long promoId, String code, BigDecimal discount) {
    }

    /** Итог проверки: либо {@code applied}, либо {@code error} по полю promoCode. */
    public record Check(Applied applied, FieldError error) {
        static Check fail(String message) {
            return new Check(null, new FieldError(FIELD, message));
        }
    }

    // ───────────── применение ─────────────

    /**
     * Правила ТЗ §6.8 / docs/db/order.md: активен, в периоде, общий лимит не исчерпан, мин. сумма, область.
     * Лимит на телефон здесь не проверяется: в QuoteRequest телефона нет — только при создании заказа.
     */
    @Transactional(readOnly = true)
    public Check check(String rawCode, OrderType type, List<VenueQuote> venues, BigDecimal subtotal,
            BigDecimal deliveryFee, OffsetDateTime now) {
        Promo promo = promos.findByCode(normalize(rawCode)).orElse(null);
        if (promo == null) {
            return Check.fail("Промокод не найден");
        }
        String invalid = validityError(promo, now);
        if (invalid != null) {
            return Check.fail(invalid);
        }
        if (promo.getUsageLimit() != null && promo.getUsedCount() >= promo.getUsageLimit()) {
            return Check.fail("Промокоды закончились");
        }
        // ⚠ мин. сумма сравнивается с подытогом всего заказа (без доставки) при любой области — ТЗ не уточняет
        if (subtotal.compareTo(promo.getMinTotal()) < 0) {
            return Check.fail("Промокод действует для заказа от " + promo.getMinTotal() + " сом");
        }
        BigDecimal base;
        switch (promo.getScope()) {
            case ALL -> base = subtotal;
            case VENUE -> {
                VenueQuote venue = venues.stream()
                        .filter(v -> Objects.equals(v.venueId(), promo.getVenueId()))
                        .findFirst()
                        .orElse(null);
                if (venue == null) {
                    return Check.fail("Промокод действует только на блюда другой точки");
                }
                base = venue.subtotal();
            }
            case DELIVERY -> {
                if (type != OrderType.DELIVERY) {
                    return Check.fail("Промокод действует только на доставку");
                }
                if (deliveryFee.signum() == 0) {
                    return Check.fail("Доставка уже бесплатная");
                }
                base = deliveryFee;
            }
            default -> throw new IllegalStateException("Неизвестная область " + promo.getScope());
        }
        return new Check(new Applied(promo.getId(), promo.getCode(), promo.discountFor(base)), null);
    }

    /** Включён и в периоде действия; null — да. */
    private static String validityError(Promo promo, OffsetDateTime now) {
        if (!promo.isActive()) {
            return "Промокод не действует";
        }
        if (promo.getStartsAt() != null && now.isBefore(promo.getStartsAt())) {
            return "Промокод ещё не действует";
        }
        if (promo.getEndsAt() != null && !now.isBefore(promo.getEndsAt())) {
            return "Срок действия промокода истёк";
        }
        return null;
    }

    /**
     * Списание в транзакции создания заказа (вызывается последним шагом — горячая строка промокода держится недолго).
     * Строка под FOR UPDATE: админ мог выключить или удалить промокод после quote — перепроверяем активность и
     * период; удалённый — «не найден». Дальше лимит на телефон под блокировкой (телефон + промокод) и атомарный
     * инкремент общего лимита. Любой отказ — 400 с ошибкой поля promoCode, заказ откатывается целиком.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void redeem(Applied applied, Long orderId, String phone) {
        Promo promo = promos.findForUpdateById(applied.promoId())
                .orElseThrow(() -> rejected("Промокод не найден"));
        String invalid = validityError(promo, OffsetDateTime.now(clock));
        if (invalid != null) {
            throw rejected(invalid);
        }
        Long promoId = promo.getId();
        Integer perPhoneLimit = promo.getPerPhoneLimit();
        // счётчик меняет native UPDATE ниже: устаревшую сущность в контексте не оставляем
        entityManager.detach(promo);
        if (perPhoneLimit != null && phone == null) {
            throw rejected("Для этого промокода нужен телефон гостя");
        }
        if (perPhoneLimit != null) {
            dbLock.lock("promo:" + promoId + ":" + phone);
            if (promos.countUsageByPhone(promoId, phone) >= perPhoneLimit) {
                throw rejected("Вы уже использовали этот промокод");
            }
        }
        if (promos.incrementUsage(promoId) == 0) {
            throw rejected("Промокоды закончились");
        }
        promos.insertUsage(promoId, orderId, phone);
    }

    /**
     * Заказ отменён целиком (гость, касса, кухня, автоотмена неоплаченного) — использование возвращается.
     * Одним {@code DELETE … RETURNING}: повторная или параллельная отмена вернёт слот ровно один раз.
     * ⚠ ТЗ §6.7 прямо говорит о возврате при отмене оплаченного; неоплаченный тоже возвращаем, иначе брошенные
     * онлайн-заказы сжигают лимит.
     * ⚠ правило скидки при частичной отмене — ждёт владельца (возврат может превысить оплату части): при отмене
     * части подзаказов промокод и скидка не трогаются.
     */
    @EventListener
    public void onVenueOrdersCancelled(VenueOrdersCancelled event) {
        orders.findById(event.orderId())
                .filter(order -> order.getStatus() == OrderStatus.CANCELLED)
                .ifPresent(order -> promos.releaseUsage(order.getId()).forEach(promos::decrementUsage));
    }

    private static BadRequestException rejected(String message) {
        return new BadRequestException("Промокод не принят", List.of(new FieldError(FIELD, message)));
    }

    static String normalize(String code) {
        return code.strip().toUpperCase(Locale.ROOT);
    }

    // ───────────── CRUD админа ─────────────

    @Transactional(readOnly = true)
    public List<PromoResponse> list() {
        return promos.findAllByOrderByIdDesc().stream().map(PromoResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public PromoResponse get(Long id) {
        return PromoResponse.from(find(id));
    }

    @Transactional
    public PromoResponse create(PromoRequest request) {
        String code = normalize(request.code());
        if (promos.findByCode(code).isPresent()) {
            throw duplicate();
        }
        Promo promo = new Promo();
        fill(promo, code, request);
        PromoResponse saved = PromoResponse.from(promos.saveAndFlush(promo));
        audit.record("PROMO_CREATE", "promo", saved.id(), Map.of("code", code));
        return saved;
    }

    /** Строка под блокировкой: проверка «лимит не меньше использованных» не разойдётся с параллельным заказом. */
    @Transactional
    public PromoResponse update(Long id, PromoRequest request) {
        Promo promo = promos.findForUpdateById(id).orElseThrow(PromoService::notFound);
        String code = normalize(request.code());
        if (promos.existsByCodeAndIdNot(code, id)) {
            throw duplicate();
        }
        if (request.usageLimit() != null && request.usageLimit() < promo.getUsedCount()) {
            throw new ConflictException("Лимит меньше уже использованных (" + promo.getUsedCount() + ")");
        }
        fill(promo, code, request);
        PromoResponse saved = PromoResponse.from(promos.saveAndFlush(promo));
        audit.record("PROMO_UPDATE", "promo", id, Map.of("code", code));
        return saved;
    }

    /** Применявшийся промокод не удаляется (на него ссылаются заказы) — его выключают ({@code active=false}). */
    @Transactional
    public void delete(Long id) {
        Promo promo = promos.findForUpdateById(id).orElseThrow(PromoService::notFound);
        if (promo.getUsedCount() > 0 || promos.isUsed(id)) {
            throw new ConflictException("Промокод уже применялся: выключите его (active=false)");
        }
        promos.delete(promo);
        audit.record("PROMO_DELETE", "promo", id, Map.of("code", promo.getCode()));
    }

    private static void fill(Promo promo, String code, PromoRequest r) {
        // масштаб как в numeric(10,2): ответ на POST/PUT совпадает с последующим GET
        promo.apply(code, r.type(), r.value().setScale(2, RoundingMode.UNNECESSARY),
                (r.minTotal() != null ? r.minTotal() : BigDecimal.ZERO).setScale(2, RoundingMode.UNNECESSARY),
                r.startsAt(), r.endsAt(), r.usageLimit(), r.perPhoneLimit(), r.scope(),
                r.scope() == Promo.Scope.VENUE ? r.venueId() : null,
                !Boolean.FALSE.equals(r.active()));
    }

    private Promo find(Long id) {
        return promos.findById(id).orElseThrow(PromoService::notFound);
    }

    private static NotFoundException notFound() {
        return new NotFoundException("Промокод не найден");
    }

    private static ConflictException duplicate() {
        return new ConflictException("Промокод с таким кодом уже есть");
    }
}
