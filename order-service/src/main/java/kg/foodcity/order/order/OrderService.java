package kg.foodcity.order.order;

import kg.foodcity.order.loyalty.LoyaltyService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import kg.foodcity.order.delivery.SavedAddressService;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.ForbiddenException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.order.QuoteResult.VenueQuote;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.DeliveryAddress;
import kg.foodcity.order.order.dto.ExternalOrderRequest;
import kg.foodcity.order.order.dto.OrderResponse;
import kg.foodcity.order.order.dto.PreorderRequest;
import kg.foodcity.order.order.dto.StaffOrderResponse;
import kg.foodcity.order.payment.PaymentRepository;
import kg.foodcity.order.payment.PaymentService;
import kg.foodcity.order.promo.PromoService;
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
import kg.foodcity.order.visit.VisitService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Оформление и просмотр заказа гостя (ТЗ §6.3–6.4, flows.md поток 1).
 * <p>
 * Создание: повторная проверка корзины в core (вне транзакции — пока ждём core, БД не держим), затем в одной
 * транзакции под блокировками — снимок цен и названий (ADR 0005), подзаказы по точкам, номер F-NNNN, токен.
 * {@code Idempotency-Key}: повтор с тем же телом → тот же заказ (200), с другим → 409.
 */
@Service
public class OrderService {

    /** Кто создал заказ без входа — в журнале статусов. */
    static final String GUEST = "GUEST";

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    static final BigDecimal MAX_MONEY = new BigDecimal("99999999.99");

    private final QuoteService quoteService;
    private final OrderStatusService statusService;
    private final OrderRepository orderRepository;
    private final StatusHistoryRepository historyRepository;
    private final OrderNumberService numbers;
    private final DbLock dbLock;
    private final SettingService settings;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;
    private final PaymentService paymentService;
    private final PaymentRepository paymentRepository;
    private final PromoService promoService;
    private final LoyaltyService loyalty;
    private final SavedAddressService savedAddresses;

    private final VisitService visitService;

    public OrderService(QuoteService quoteService, OrderStatusService statusService, OrderRepository orderRepository,
            StatusHistoryRepository historyRepository, OrderNumberService numbers, DbLock dbLock,
            SettingService settings, ObjectMapper objectMapper, Clock clock, PlatformTransactionManager txManager,
            ApplicationEventPublisher events,
            PaymentService paymentService, PaymentRepository paymentRepository, PromoService promoService, LoyaltyService loyalty,
            SavedAddressService savedAddresses, VisitService visitService) {
        this.visitService = visitService;
        this.quoteService = quoteService;
        this.statusService = statusService;
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.numbers = numbers;
        this.dbLock = dbLock;
        this.settings = settings;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.events = events;
        this.paymentService = paymentService;
        this.paymentRepository = paymentRepository;
        this.promoService = promoService;
        this.loyalty = loyalty;
        this.savedAddresses = savedAddresses;
    }

    /** Результат оформления: заказ и признак «создан сейчас» (201) или «повтор ключа» (200). */
    public record CreateResult(OrderResponse order, boolean created) {
    }

    public CreateResult createExternal(ExternalOrderRequest external, Lang lang, Jwt cashier) {
        OrderSource source = OrderSource.valueOf(external.source());
        String duplicate = "Заказ " + external.label() + " уже зарегистрирован";
        if (orderRepository.existsBySourceAndExternalRef(source, external.externalRef())) {
            throw new ConflictException(duplicate);
        }
        CreateOrderRequest cart = external.toCart();
        if (cart.items().stream().anyMatch(item -> item.course() > 0)) {
            throw new BadRequestException("Курсы подачи недоступны для внешнего заказа");
        }
        QuoteResult quote = validQuote(cart, null);
        try {
            return tx.execute(status -> persist(cart, UUID.randomUUID().toString(), hash(external), lang,
                    cashier, true, quote, null, external));
        } catch (DataIntegrityViolationException e) {
            // Параллельная регистрация могла завершиться после первой проверки.
            if (orderRepository.existsBySourceAndExternalRef(source, external.externalRef())) {
                throw new ConflictException(duplicate);
            }
            throw e;
        }
    }

    public CreateResult create(CreateOrderRequest request, String idempotencyKey, Lang headerLang, Jwt caller) {
        if (request.paymentMethod() == PaymentMethod.AGGREGATOR) {
            throw new BadRequestException("Оплата агрегатором доступна только для внешнего заказа");
        }
        requireUuid(idempotencyKey);
        String hash = hash(request);
        CreateResult replay = tx.execute(status -> orderRepository.findByIdempotencyKey(idempotencyKey)
                .map(existing -> replay(existing, hash))
                .orElse(null));
        if (replay != null) {
            return replay;
        }
        String role = caller != null ? caller.getClaimAsString("role") : null;
        boolean waiter = "WAITER".equals(role);
        // сотрудник оформляет за гостя (официант у стола, кассир на кассе): лимит «1 неоплаченный на стол» не для него
        boolean staff = waiter || "CASHIER".equals(role);
        // заказ без телефона — только за гостя от сотрудника (ТЗ С7); гость сам указывает телефон для связи
        if (request.phone() == null && !staff) {
            throw new BadRequestException("Проверьте поля формы",
                    List.of(new FieldError("phone", "Укажите телефон")));
        }
        if (waiter && request.type() != OrderType.DINE_IN) {
            throw new BadRequestException("Официант оформляет только заказ за столом");
        }
        // ТЗ v1.0 §3: в зале заказ принимает официант; гость по QR сам не заказывает, пока владелец не включит флаг
        if (request.type() == OrderType.DINE_IN && !staff && !settings.getBoolean(SettingKey.GUEST_QR_ORDERING_ENABLED)) {
            throw new ForbiddenException("Заказ за столом принимает официант");
        }
        // R3b: курсы подаёт официант — только его заказ за столом с оплатой после еды
        boolean courses = request.items().stream().anyMatch(i -> i.course() > 0);
        if (courses && !(waiter && request.type() == OrderType.DINE_IN && request.paymentMethod() == PaymentMethod.CASH)) {
            throw new BadRequestException("Курсы подачи — только в заказе официанта за столом с оплатой на месте");
        }
        QuoteResult quote = validQuote(request, customerId(caller));
        // официант работает только в своём зале (ТЗ §4)
        if (waiter && !Objects.equals(quote.table().hallId(), hallOf(caller))) {
            throw new ForbiddenException("Это стол другого зала");
        }
        return tx.execute(status -> persist(request, idempotencyKey, hash, headerLang, caller, staff, quote, null, null));
    }

    /**
     * Предзаказ к брони от core (AT-10b): тот же расчёт и снимок, что у заказа гостя. {@code Idempotency-Key} — только
     * {@code reservation-<reservationId>} этой брони (иначе 400), без заголовка — он же: на бронь один живой предзаказ
     * (ещё и частичный UNIQUE {@code orders(reservation_id)}, V7). Повтор с тем же телом → тот же заказ, с другим → 409.
     * Лимиты неоплаченных «на месте» не действуют: у брони свой лимит в core (2 активные на телефон).
     */
    public CreateResult createPreorder(PreorderRequest preorder, String idempotencyKey) {
        if (preorder.paymentMethod() == PaymentMethod.AGGREGATOR) {
            throw new BadRequestException("Оплата агрегатором недоступна для предзаказа");
        }
        String key = "reservation-" + preorder.reservationId();
        if (idempotencyKey != null && !idempotencyKey.equals(key)) {
            throw new BadRequestException("Idempotency-Key должен быть " + key);
        }
        String hash = hash(preorder);
        CreateResult replay = tx.execute(status -> orderRepository.findByIdempotencyKey(key)
                .map(existing -> replay(existing, hash))
                .orElse(null));
        if (replay != null) {
            return replay;
        }
        CreateOrderRequest request = preorder.toCart();
        QuoteResult quote = validQuote(request, preorder.customerId());
        try {
            return tx.execute(status -> persist(request, key, hash, Lang.ru, null, true, quote, preorder, null));
        } catch (DataIntegrityViolationException e) {
            // UNIQUE живого предзаказа брони: он уже есть — тот же (по телу) или 409
            return tx.execute(status -> orderRepository.findFirstByReservationIdOrderByIdDesc(preorder.reservationId())
                    .filter(o -> o.getStatus() != OrderStatus.CANCELLED)
                    .map(existing -> replay(existing, hash))
                    .orElseThrow(() -> e));
        }
    }

    /**
     * core отменил бронь (AT-10b): неначатые подзаказы её предзаказа ({@code AWAITING_PAYMENT}, {@code SCHEDULED},
     * {@code NEW}) отменяются через state machine с причиной; деньги за оплаченные возвращает модуль оплаты по
     * {@link VenueOrdersCancelled}, как при отмене кассой. Повтор — без изменений. Не предзаказ этой брони — 409.
     *
     * @return id подзаказов, которые остались неотменёнными (уже готовятся или выданы); пусто — отменено всё
     */
    public List<Long> cancelPreorder(Long orderId, Long reservationId, String reason) {
        return tx.execute(status -> {
            Order order = orderRepository.findByIdForUpdate(orderId)
                    .orElseThrow(() -> new NotFoundException("Заказ не найден"));
            if (order.getType() != OrderType.PREORDER || !Objects.equals(order.getReservationId(), reservationId)) {
                throw new ConflictException("Это не предзаказ брони " + reservationId);
            }
            return cancelLocked(order, reason);
        });
    }

    /**
     * То же по id брони — когда ответ на preorder потерялся и id заказа в брони нет. Нет предзаказа — 404
     * (core считает отмену выполненной).
     */
    public List<Long> cancelPreorderByReservation(Long reservationId, String reason) {
        Long orderId = tx.execute(status -> orderRepository.findFirstByReservationIdOrderByIdDesc(reservationId)
                .map(Order::getId)
                .orElseThrow(() -> new NotFoundException("Предзаказа брони нет")));
        return cancelPreorder(orderId, reservationId, reason);
    }

    private List<Long> cancelLocked(Order order, String reason) {
        order.getVenueOrders().stream()
                .filter(v -> VenueOrderStatus.GUEST_CANCELLABLE.contains(v.getStatus()))
                .map(VenueOrder::getId)
                .toList()
                .forEach(id -> statusService.cancel(id, reason, OrderStatusService.SYSTEM));
        List<Long> notCancelled = order.getVenueOrders().stream()
                .filter(v -> v.getStatus() != VenueOrderStatus.CANCELLED)
                .map(VenueOrder::getId)
                .toList();
        if (!notCancelled.isEmpty()) {
            log.warn("Предзаказ {} брони {} отменён частично: подзаказы {} уже готовятся или выданы", order.getId(),
                    order.getReservationId(), notCancelled);
        }
        return notCancelled;
    }

    /** Расчёт без ошибок в корзине и в пределах numeric(10,2). */
    private QuoteResult validQuote(CreateOrderRequest request, Long customerId) {
        QuoteResult quote = quoteService.quote(request, customerId);
        if (!quote.errors().isEmpty()) {
            throw new BadRequestException("Корзину нужно поправить", quote.errors());
        }
        // numeric(10,2) вмещает до 99 999 999.99: больше — ошибка гостю (400), а не падение INSERT (500)
        if (quote.subtotal().compareTo(MAX_MONEY) > 0 || quote.total().compareTo(MAX_MONEY) > 0) {
            throw new BadRequestException("Сумма заказа слишком большая");
        }
        return quote;
    }

    /** {@code preorder} не null — предзаказ брони: стол, клиент и бронь берутся из него (AT-10b). */
    private CreateResult persist(CreateOrderRequest request, String idempotencyKey, String hash, Lang headerLang,
            Jwt caller, boolean staff, QuoteResult quote, PreorderRequest preorder, ExternalOrderRequest external) {
        // Второй запрос с тем же ключом ждёт здесь, пока первый не закоммитит, и затем видит его заказ
        dbLock.lock("idempotency:" + idempotencyKey);
        var existing = orderRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), hash);
        }
        String tableNumber = request.type() == OrderType.DINE_IN ? quote.table().number() : null;
        Long hallId = tableNumber != null ? quote.table().hallId() : null;
        if (preorder != null) {
            // стол брони — только для показа (касса, кухня); зала нет (hallId null): официант и лимит стола не при чём
            tableNumber = preorder.tableNumber();
        } else if (request.paymentMethod() == PaymentMethod.CASH) {
            checkUnpaidLimits(request.phone(), hallId, tableNumber, staff);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        Order order = new Order();
        order.setBusinessDate(numbers.businessDate(now));
        order.setNumber(numbers.next(order.getBusinessDate()));
        order.setPublicToken(newPublicToken());
        order.setCustomerId(preorder != null ? preorder.customerId() : customerId(caller));
        order.setReservationId(preorder != null ? preorder.reservationId() : null);
        order.setCustomerName(request.customerName().strip());
        order.setPhone(request.phone());
        order.setType(request.type());
        order.setTableNumber(tableNumber);
        order.setHallId(hallId);
        order.setServeToTable(request.type() == OrderType.DINE_IN && !Boolean.FALSE.equals(request.serveToTable()));
        order.setScheduledAt(request.type() == OrderType.PREORDER ? request.scheduledAt() : null);
        order.setPaymentMethod(request.paymentMethod());
        OrderSource source = staff && preorder == null ? OrderSource.STAFF
                : request.type() == OrderType.DINE_IN ? OrderSource.QR : OrderSource.WEB;
        if (external != null) {
            order.setSource(OrderSource.valueOf(external.source()), external.externalRef());
            order.setPaymentStatus(PaymentStatus.PAID);
        } else {
            order.setSource(source, null);
            order.setPaymentStatus(PaymentStatus.UNPAID);
        }
        order.setMoney(quote.subtotal(), quote.discount(), quote.pointsUsed(), BigDecimal.ZERO.setScale(2),
                quote.deliveryFee(), quote.total());
        order.setPromoCode(quote.promo() != null ? quote.promo().code() : null);
        order.setComment(request.comment());
        order.setLang(request.lang() != null ? request.lang() : headerLang);
        order.setIdempotencyKey(idempotencyKey);
        order.setRequestHash(hash);
        order.setConsentAt(external == null ? now : null);
        order.setCreatedAt(now);

        VenueOrderStatus first = firstStatus(request);
        for (VenueQuote venue : quote.venues()) {
            // курс 1–3 ждёт «Подать курс» (R3b): кухня его не видит
            VenueOrderStatus status = venue.course() > 0 && first == VenueOrderStatus.NEW ? VenueOrderStatus.HELD : first;
            VenueOrder venueOrder = new VenueOrder(venue.venueId(), venue.name().kg(), venue.name().ru(), status,
                    venue.prepMinutes());
            venueOrder.setCourse(venue.course());
            venue.items().forEach(venueOrder::addItem);
            order.addVenueOrder(venueOrder);
        }
        order.setStatus(OrderStatus.derive(order.getType(), null, false, List.of(first)));
        if (request.type() == OrderType.DELIVERY) {
            DeliveryAddress a = request.delivery();
            order.setDelivery(new Delivery(a.address(), a.landmark(), a.entrance(), a.floor(), a.apartment(),
                    a.comment()));
            if (order.getCustomerId() != null) {
                savedAddresses.remember(order.getCustomerId(), a, now);
            }
        }
        if (preorder == null && request.type() == OrderType.DINE_IN) {
            // R1 (ТЗ v1.0 §6.3): заказ зала — в визит стола; официант без визита открывает стол этим заказом
            visitService.attach(order, caller);
        }
        orderRepository.saveAndFlush(order);

        String by = caller != null ? caller.getSubject() : preorder != null ? OrderStatusService.SYSTEM : GUEST;
        historyRepository.save(new StatusHistory(order.getId(), null, null, order.getStatus().name(), by, now));
        order.getVenueOrders().forEach(v -> historyRepository.save(
                new StatusHistory(order.getId(), v.getId(), null, v.getStatus().name(), by, now)));
        // новый подзаказ появится на экране кухни (после коммита)
        events.publishEvent(new OrderChangedEvent(order.getId(),
                order.getVenueOrders().stream().map(VenueOrder::getId).toList()));
        if (request.paymentMethod() == PaymentMethod.ONLINE) {
            // в той же транзакции: банк не принял платёж — заказа без платежа не остаётся
            paymentService.createForOrder(order);
        } else if (external != null) {
            paymentService.recordAggregator(order, by);
        }
        if (quote.promo() != null) {
            // последним шагом: строка промокода под блокировкой до коммита; отказ откатывает заказ целиком
            promoService.redeem(quote.promo(), order.getId(), order.getPhone());
        }
        if (quote.pointsUsed().signum() > 0) {
            // баланс перепроверяется под блокировкой счёта: не хватает — откат всего заказа (400)
            loyalty.spend(order.getCustomerId(), order.getId(), quote.pointsUsed());
        }
        return new CreateResult(toResponse(order), true);
    }

    /**
     * Онлайн — ждёт оплаты; на месте — сразу на кухню (кассовый заказ с меткой «не оплачено», ТЗ §3),
     * предзаказ — ждёт своего времени.
     */
    private static VenueOrderStatus firstStatus(CreateOrderRequest request) {
        if (request.paymentMethod() == PaymentMethod.ONLINE) {
            return VenueOrderStatus.AWAITING_PAYMENT;
        }
        return request.type() == OrderType.PREORDER ? VenueOrderStatus.SCHEDULED : VenueOrderStatus.NEW;
    }

    /**
     * Не больше ⚠ {@code cashier.unpaid_per_phone} активных неоплаченных заказов «на месте» на телефон (ТЗ §3) и
     * не больше одного на стол (решение 2026-12-22: QR на столе статичен, его фото позволяет заказать из дома).
     * Официант стоит у стола, кассир видит гостя — для них лимит стола не действует. Блокировка — чтобы два заказа
     * не проскочили разом.
     */
    private void checkUnpaidLimits(String phone, Long hallId, String tableNumber, boolean staff) {
        // без телефона (заказ сотрудника за гостя) лимит «на телефон» считать не по чему
        if (phone != null) {
            dbLock.lock("phone:" + phone);
        }
        if (phone != null
                && orderRepository.countUnpaidByPhone(phone) >= settings.getInt(SettingKey.CASHIER_UNPAID_PER_PHONE)) {
            throw new ConflictException("На этот телефон уже есть неоплаченный заказ: оплатите его или выберите онлайн-оплату");
        }
        if (tableNumber != null && !staff) {
            dbLock.lock("table:" + hallId + ":" + tableNumber);
            if (orderRepository.countUnpaidByTable(hallId, tableNumber) >= 1) {
                throw new ConflictException("За этим столом уже есть неоплаченный заказ: позовите официанта");
            }
        }
    }

    private CreateResult replay(Order existing, String hash) {
        if (!existing.getRequestHash().equals(hash)) {
            throw new ConflictException("Этот Idempotency-Key уже использован для другого заказа");
        }
        return new CreateResult(toResponse(existing), false);
    }

    public OrderResponse getByToken(String token) {
        return tx.execute(status -> toResponse(findByToken(token)));
    }

    /** Отмена гостем по секретной ссылке; правила — в {@link OrderStatusService#cancelByGuest}. */
    public OrderResponse cancelByGuest(String token) {
        return tx.execute(status -> {
            // только id: сам заказ и подзаказы читаются уже под блокировкой в OrderStatusService
            Long orderId = orderRepository.findIdByPublicToken(token)
                    .orElseThrow(() -> new NotFoundException("Заказ не найден"));
            return toResponse(statusService.cancelByGuest(orderId));
        });
    }

    /**
     * «Мои заказы» клиента (GET /api/me/orders): последние 50, свежие сверху. Схема {@code Order}: это данные самого
     * клиента, адрес и имя нужны для повтора заказа. Клиент — subject JWT (роль CUSTOMER проверяет SecurityConfig).
     */
    public List<StaffOrderResponse> listMine(Jwt caller) {
        return tx.execute(status -> {
            // shortcut: последние 50 без пагинации — хватает для повтора; курсор, когда понадобится вся история
            List<Order> found = orderRepository.findTop50ByCustomerIdOrderByCreatedAtDescIdDesc(
                    Long.valueOf(caller.getSubject()));
            Map<Long, Long> paymentIds = new HashMap<>();
            if (!found.isEmpty()) {
                paymentRepository.findLastIdsByOrderIds(found.stream().map(Order::getId).toList())
                        .forEach(row -> paymentIds.put((Long) row[0], (Long) row[1]));
            }
            return found.stream()
                    .map(o -> StaffOrderResponse.from(o, numbers.format(o.getNumber()), paymentIds.get(o.getId())))
                    .toList();
        });
    }

    Order findByToken(String token) {
        return orderRepository.findByPublicToken(token)
                .orElseThrow(() -> new NotFoundException("Заказ не найден"));
    }

    OrderResponse toResponse(Order order) {
        return OrderResponse.from(order, numbers.format(order.getNumber()),
                paymentRepository.findLastIdByOrderId(order.getId()));
    }

    private static Long hallOf(Jwt caller) {
        Object hall = caller.getClaim("hallId");
        return hall instanceof Number n ? n.longValue() : null;
    }

    private static Long customerId(Jwt caller) {
        return caller != null && "CUSTOMER".equals(caller.getClaimAsString("role"))
                ? Long.valueOf(caller.getSubject())
                : null;
    }

    /** Секрет ссылки {@code /o/{token}}: 24 случайных байта в base64url → 32 символа (common.yaml {@code Token}). */
    public static String newPublicToken() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static void requireUuid(String idempotencyKey) {
        try {
            UUID.fromString(idempotencyKey);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Idempotency-Key должен быть UUID");
        }
    }

    /** SHA-256 тела запроса: тот же ключ с другим телом — это другой заказ, его нельзя молча подменить. */
    private String hash(Object request) {
        try {
            byte[] json = objectMapper.writeValueAsBytes(request);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Не удалось посчитать хэш запроса", e);
        }
    }
}
