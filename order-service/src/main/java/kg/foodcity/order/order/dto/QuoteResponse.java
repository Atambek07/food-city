package kg.foodcity.order.order.dto;

import java.math.BigDecimal;
import java.util.List;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.QuoteResult;

/** Итог корзины и ошибки по позициям (схема {@code Quote} в order.yaml). */
public record QuoteResponse(
        List<QuoteVenue> venues,
        BigDecimal subtotal,
        BigDecimal discount,
        BigDecimal pointsUsed,
        BigDecimal deliveryFee,
        BigDecimal total,
        List<FieldError> errors) {

    /** Будущий подзаказ точки. */
    public record QuoteVenue(Long venueId, LocalizedText venueName, List<OrderItemResponse> items,
            BigDecimal subtotal) {
    }

    public static QuoteResponse from(QuoteResult quote, Lang lang) {
        List<QuoteVenue> venues = quote.venues().stream()
                .map(v -> new QuoteVenue(v.venueId(), v.name(),
                        v.items().stream().map(item -> OrderItemResponse.from(item, lang)).toList(),
                        v.subtotal()))
                .toList();
        return new QuoteResponse(venues, quote.subtotal(), quote.discount(), quote.pointsUsed(),
                quote.deliveryFee(), quote.total(), quote.errors());
    }
}
