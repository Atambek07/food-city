package kg.foodcity.core.dish.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Тело запроса стоп-листа (схема {@code AvailabilityRequest} контракта, BK-07): у блюда и у варианта модификатора.
 *
 * @param available {@code false} — на стоп (закончился продукт), {@code true} — снова доступно
 */
public record AvailabilityRequest(@NotNull(message = "Укажите available: true или false") Boolean available) {
}
