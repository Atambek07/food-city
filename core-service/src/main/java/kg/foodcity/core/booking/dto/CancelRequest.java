package kg.foodcity.core.booking.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Отмена брони кассиром: причина обязательна, гость увидит её на странице брони. */
public record CancelRequest(
        @NotBlank(message = "Укажите причину отмены") @Size(max = 500, message = "Причина — до 500 символов")
        String reason) {
}
