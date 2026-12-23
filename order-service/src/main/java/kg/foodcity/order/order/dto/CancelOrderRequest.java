package kg.foodcity.order.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Тело {@code POST /internal/orders/{id}/cancel} и {@code /internal/orders/cancel-by-reservation} (схема
 * {@code InternalCancelRequest} в order.yaml, AT-10b): бронь сверяется с заказом.
 */
public record CancelOrderRequest(
        @NotNull(message = "Укажите бронь") @Positive Long reservationId,
        @NotBlank(message = "Укажите причину") @Size(max = 500, message = "Причина длиннее 500 символов")
        String reason) {
}
