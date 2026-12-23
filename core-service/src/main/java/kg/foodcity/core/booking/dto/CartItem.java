package kg.foodcity.core.booking.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Позиция предзаказа (схема {@code CartItem} в common.yaml). Цены считает order-service через quote. */
public record CartItem(
        @NotNull(message = "Укажите блюдо") Long dishId,
        @NotNull(message = "Укажите количество") @Min(value = 1, message = "Количество — от 1")
        @Max(value = 999, message = "Количество — до 999") Integer qty,
        List<Long> optionIds,
        @Size(max = 500, message = "Комментарий — до 500 символов") String comment) {
}
