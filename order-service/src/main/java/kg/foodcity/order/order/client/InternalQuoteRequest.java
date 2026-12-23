package kg.foodcity.order.order.client;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.order.order.dto.CartItem;

/** Тело {@code POST /internal/quote} (схема {@code InternalQuoteRequest} в core.yaml). */
public record InternalQuoteRequest(
        List<CartItem> items,
        // ISO-8601 со смещением (date-time по контракту) при любой настройке ObjectMapper
        @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime at,
        String tableQrToken) {
}
