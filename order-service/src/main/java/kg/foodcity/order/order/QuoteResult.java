package kg.foodcity.order.order;

import java.math.BigDecimal;
import java.util.List;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.client.InternalQuoteResponse.QuotedTable;
import kg.foodcity.order.promo.PromoService;

/**
 * Посчитанная корзина: группы по точкам с готовыми (ещё не сохранёнными) позициями-снимками, деньги и ошибки.
 * {@code promo} — принятый промокод (null — нет или с ошибкой), его списывает создание заказа.
 * quote отдаёт её гостю, создание заказа сохраняет те же позиции (ADR 0005) — расчёт один.
 */
public record QuoteResult(
        List<VenueQuote> venues,
        QuotedTable table,
        BigDecimal subtotal,
        BigDecimal discount,
        BigDecimal pointsUsed,
        BigDecimal deliveryFee,
        BigDecimal total,
        List<FieldError> errors,
        PromoService.Applied promo) {

    /** Будущий подзаказ: позиции одной точки, их сумма и самое долгое время готовки. */
    public record VenueQuote(Long venueId, LocalizedText name, List<OrderItem> items, BigDecimal subtotal,
            int prepMinutes, int course) {
    }
}
