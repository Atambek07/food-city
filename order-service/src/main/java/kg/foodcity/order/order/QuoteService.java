package kg.foodcity.order.order;

import kg.foodcity.order.loyalty.LoyaltyService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.QuoteResult.VenueQuote;
import kg.foodcity.order.order.client.CoreClient;
import kg.foodcity.order.order.client.InternalQuoteRequest;
import kg.foodcity.order.order.client.InternalQuoteResponse;
import kg.foodcity.order.order.client.InternalQuoteResponse.QuotedItem;
import kg.foodcity.order.order.client.InternalQuoteResponse.QuotedTable;
import kg.foodcity.order.order.client.InternalQuoteResponse.QuotedVenue;
import kg.foodcity.order.order.dto.CartItem;
import kg.foodcity.order.order.dto.CartRequest;
import kg.foodcity.order.promo.PromoService;
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
import org.springframework.stereotype.Service;

/**
 * Расчёт корзины на сервере (ТЗ §6.3): цены, модификаторы, стоп-лист и часы работы проверяет core
 * ({@code /internal/quote}), здесь — разбивка по точкам, бар этажа, доставка по настройкам, промокод и итог.
 * Деньги — {@code BigDecimal}, HALF_UP (ТЗ §15); цена с фронта не принимается вовсе.
 * <p>
 * Не хватает поля для типа заказа → 400. Остальные проблемы (стоп-лист, точка закрыта, сумма доставки) — в
 * {@code errors} с ответом 200: гость видит их у позиций и правит корзину.
 */
@Service
public class QuoteService {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    private final CoreClient coreClient;
    private final SettingService settings;
    private final Clock clock;
    private final PromoService promoService;
    private final LoyaltyService loyalty;

    public QuoteService(CoreClient coreClient, SettingService settings, Clock clock, PromoService promoService,
            LoyaltyService loyalty) {
        this.coreClient = coreClient;
        this.settings = settings;
        this.clock = clock;
        this.promoService = promoService;
        this.loyalty = loyalty;
    }

    public QuoteResult quote(CartRequest request) {
        return quote(request, null);
    }

    /** {@code customerId} — клиент из токена (null — гость или сотрудник): только он платит баллами (ТЗ §6.9). */
    public QuoteResult quote(CartRequest request, Long customerId) {
        requireFieldsOfType(request);
        OffsetDateTime now = OffsetDateTime.now(clock);
        boolean preorder = request.type() == OrderType.PREORDER;
        String tableToken = request.type() == OrderType.DINE_IN ? request.tableQrToken() : null;
        InternalQuoteResponse core = coreClient.quote(
                new InternalQuoteRequest(request.items(), preorder ? request.scheduledAt() : now, tableToken));

        List<FieldError> errors = new ArrayList<>(core.errors());
        if (preorder && !request.scheduledAt().isAfter(now)) {
            errors.add(new FieldError("scheduledAt", "Время предзаказа уже прошло"));
        }
        if (tableToken != null && core.table() == null) {
            errors.add(new FieldError("tableQrToken", "Стол не найден"));
        }

        List<VenueQuote> venues = groupByVenue(request, core, errors, preorder);
        BigDecimal subtotal = venues.stream().map(VenueQuote::subtotal).reduce(ZERO, BigDecimal::add);
        BigDecimal deliveryFee = request.type() == OrderType.DELIVERY ? deliveryFee(subtotal, errors) : ZERO;
        BigDecimal discount = ZERO;
        PromoService.Applied promo = null;
        if (request.promoCode() != null && !request.promoCode().isBlank()) {
            PromoService.Check check = promoService.check(request.promoCode(), request.type(), venues, subtotal,
                    deliveryFee, now);
            if (check.error() != null) {
                errors.add(check.error());
            } else {
                promo = check.applied();
                discount = promo.discount();
            }
        }
        BigDecimal pointsUsed = ZERO;
        if (request.pointsToUse() != null && request.pointsToUse().signum() != 0) {
            LoyaltyService.Check points = loyalty.check(customerId, request.pointsToUse(), subtotal.subtract(discount));
            if (points.error() != null) {
                errors.add(points.error());
            } else {
                pointsUsed = points.points();
            }
        }
        BigDecimal total = subtotal.subtract(discount).subtract(pointsUsed).add(deliveryFee);
        return new QuoteResult(venues, core.table(), subtotal, discount, pointsUsed, deliveryFee, total,
                List.copyOf(errors), promo);
    }

    private static void requireFieldsOfType(CartRequest request) {
        switch (request.type()) {
            case DINE_IN -> {
                if (request.tableQrToken() == null) {
                    throw missing("tableQrToken", "Отсканируйте QR-код стола");
                }
            }
            case PREORDER -> {
                if (request.scheduledAt() == null) {
                    throw missing("scheduledAt", "Укажите время предзаказа");
                }
            }
            case DELIVERY -> {
                if (request.delivery() == null) {
                    throw missing("delivery", "Укажите адрес доставки");
                }
            }
            case PICKUP -> {
                // для «с собой» дополнительных полей нет
            }
        }
    }

    private static BadRequestException missing(String field, String message) {
        return new BadRequestException("Проверьте поля формы", List.of(new FieldError(field, message)));
    }

    /** Позиции → подзаказы по точкам в порядке корзины; позиции закрытых точек — в ошибки и не в сумму. */
    private static List<VenueQuote> groupByVenue(CartRequest request, InternalQuoteResponse core,
            List<FieldError> errors, boolean preorder) {
        Map<Long, QuotedVenue> venueById = core.venues().stream()
                .collect(Collectors.toMap(QuotedVenue::venueId, Function.identity(), (a, b) -> a));
        Set<String> fieldsWithError = errors.stream().map(FieldError::field).collect(Collectors.toSet());
        Station bar = barOf(request.type(), core.table());
        // R3b: подзаказ = точка + курс подачи (курс 0 — сразу; у гостя курсов нет, всё в курсе 0)
        Map<List<Long>, List<QuotedItem>> byVenue = new LinkedHashMap<>();
        for (QuotedItem quoted : core.items()) {
            QuotedVenue venue = venueById.get(quoted.venueId());
            if (venue == null) {
                throw new IllegalStateException("core не вернул точку " + quoted.venueId());
            }
            String field = "items[" + quoted.index() + "]";
            if (!venue.openAt()) {
                if (!fieldsWithError.contains(field)) {
                    errors.add(new FieldError(field,
                            preorder ? "Точка закрыта в выбранное время" : "Точка сейчас закрыта"));
                }
                continue;
            }
            long course = request.items().get(quoted.index()).course();
            byVenue.computeIfAbsent(List.of(quoted.venueId(), course), id -> new ArrayList<>()).add(quoted);
        }
        return byVenue.values().stream()
                .map(items -> toVenueQuote(venueById.get(items.getFirst().venueId()).name(), items, request, bar))
                .toList();
    }

    private static VenueQuote toVenueQuote(LocalizedText venueName, List<QuotedItem> quotedItems,
            CartRequest request, Station bar) {
        List<OrderItem> items = new ArrayList<>();
        BigDecimal subtotal = ZERO;
        int prepMinutes = 1;
        for (QuotedItem quoted : quotedItems) {
            CartItem cart = request.items().get(quoted.index());
            BigDecimal unitPrice = money(quoted.unitPrice());
            BigDecimal lineTotal = money(unitPrice.multiply(BigDecimal.valueOf(cart.qty())));
            OrderItem item = new OrderItem(quoted.dishId(), quoted.name().kg(), quoted.name().ru(),
                    quoted.station() != null ? quoted.station() : bar, unitPrice, cart.qty(), cart.comment(),
                    lineTotal);
            if (quoted.combo() != null) {
                item.setCombo(quoted.combo().name().kg(), quoted.combo().name().ru());
            }
            quoted.modifiers().forEach(m -> item.addMod(new OrderItemMod(m.groupName().kg(), m.groupName().ru(),
                    m.optionName().kg(), m.optionName().ru(), money(m.priceDelta()))));
            items.add(item);
            subtotal = subtotal.add(lineTotal);
            prepMinutes = Math.max(prepMinutes, quoted.prepMinutes());
        }
        return new VenueQuote(quotedItems.getFirst().venueId(), venueName, items, subtotal, prepMinutes,
                request.items().get(quotedItems.getFirst().index()).course());
    }

    /**
     * Напитки (у позиции нет цеха) — на бар этажа, где стол; доставка, «с собой» и предзаказ — на бар 1 этажа,
     * он работает 24/7 (ТЗ §3).
     */
    static Station barOf(OrderType type, QuotedTable table) {
        if (type != OrderType.DINE_IN || table == null) {
            return Station.BAR_1;
        }
        return switch (table.floor()) {
            case 1 -> Station.BAR_1;
            case 2 -> Station.BAR_2;
            case 3 -> Station.BAR_3;
            default -> throw new IllegalStateException("Нет бара для этажа " + table.floor());
        };
    }

    /** Доставка (ТЗ §6.5): все значения ⚠ — из настроек {@code delivery.*}, не из кода. */
    private BigDecimal deliveryFee(BigDecimal subtotal, List<FieldError> errors) {
        if (!settings.getBoolean(SettingKey.DELIVERY_ENABLED)) {
            errors.add(new FieldError("type", "Доставка сейчас не работает"));
        }
        BigDecimal minTotal = settings.getMoney(SettingKey.DELIVERY_MIN_TOTAL);
        if (subtotal.compareTo(minTotal) < 0) {
            errors.add(new FieldError("subtotal", "Минимальная сумма заказа на доставку — " + minTotal + " сом"));
        }
        return subtotal.compareTo(settings.getMoney(SettingKey.DELIVERY_FREE_FROM)) >= 0
                ? ZERO
                : settings.getMoney(SettingKey.DELIVERY_FEE);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
