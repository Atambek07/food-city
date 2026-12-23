package kg.foodcity.order.kitchen.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Принять подзаказ: время готовности, которое подтвердил или изменил повар (схема {@code AcceptRequest}). */
public record AcceptRequest(
        @NotNull(message = "Укажите время готовности")
        @Min(value = 1, message = "Время готовности — от 1 минуты")
        @Max(value = 240, message = "Время готовности — не больше 240 минут")
        Integer etaMinutes) {
}
