package kg.foodcity.order.order.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Позиция корзины (схема {@code CartItem} в common.yaml). Цены не передаются — их считает сервер (ТЗ §15).
 * Тот же объект уходит в core в {@code POST /internal/quote}.
 */
public record CartItem(
        @NotNull(message = "Укажите блюдо") @Positive(message = "Неверный id блюда") Long dishId,

        // верхняя граница — защита от переполнения суммы numeric(10,2), а не бизнес-лимит
        @NotNull(message = "Укажите количество")
        @Min(value = 1, message = "Количество должно быть больше 0")
        @Max(value = 999, message = "Слишком большое количество")
        Integer qty,

        @Size(max = 50, message = "Слишком много вариантов") List<@NotNull @Positive Long> optionIds,

        @Size(max = 500, message = "Комментарий длиннее 500 символов") String comment) {

    public CartItem {
        optionIds = optionIds == null ? List.of() : List.copyOf(optionIds);
    }
}
