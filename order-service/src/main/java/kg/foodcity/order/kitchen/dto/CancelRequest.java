package kg.foodcity.order.kitchen.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Отмена подзаказа кухней — только с причиной (ТЗ §10, схема {@code CancelRequest}). */
public record CancelRequest(
        @NotBlank(message = "Укажите причину отмены")
        @Size(max = 500, message = "Причина длиннее 500 символов")
        String reason) {
}
