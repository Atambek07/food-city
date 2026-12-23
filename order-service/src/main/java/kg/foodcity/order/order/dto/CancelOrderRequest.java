package kg.foodcity.order.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Тело {@code POST /internal/orders/{id}/cancel} (схема {@code InternalCancelRequest} в order.yaml, AT-10b). */
public record CancelOrderRequest(
        @NotBlank(message = "Укажите причину") @Size(max = 500, message = "Причина длиннее 500 символов")
        String reason) {
}
