package kg.foodcity.order.order.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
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
        // блюдо или комбо — что-то одно (isDishXorCombo)
        @Positive(message = "Неверный id блюда") Long dishId,

        // верхняя граница — защита от переполнения суммы numeric(10,2), а не бизнес-лимит
        @NotNull(message = "Укажите количество")
        @Min(value = 1, message = "Количество должно быть больше 0")
        @Max(value = 999, message = "Слишком большое количество")
        Integer qty,

        @Size(max = 50, message = "Слишком много вариантов") List<@NotNull @Positive Long> optionIds,

        @Size(max = 500, message = "Комментарий длиннее 500 символов") String comment,

        // комбо (AT-14a): по одному блюду на слот в порядке слотов, цену считает core
        @Positive(message = "Неверный id комбо") Long comboId,

        @Size(max = 10, message = "Слишком много слотов") List<@NotNull @Valid ComboItem> comboItems) {

    public CartItem {
        optionIds = optionIds == null ? List.of() : List.copyOf(optionIds);
        comboItems = comboItems == null ? List.of() : List.copyOf(comboItems);
    }

    /** Позиция-блюдо (как до комбо): блюдо, количество, варианты, комментарий. */
    public CartItem(Long dishId, Integer qty, List<Long> optionIds, String comment) {
        this(dishId, qty, optionIds, comment, null, null);
    }

    @JsonIgnore
    @AssertTrue(message = "Укажите блюдо или комбо — что-то одно")
    public boolean isDishXorCombo() {
        return (dishId == null) != (comboId == null);
    }

    /** Выбор в слоте комбо: блюдо слота и его варианты. */
    public record ComboItem(
            @NotNull(message = "Укажите блюдо слота") @Positive(message = "Неверный id блюда") Long dishId,
            @Size(max = 50, message = "Слишком много вариантов") List<@NotNull @Positive Long> optionIds) {

        public ComboItem {
            optionIds = optionIds == null ? List.of() : List.copyOf(optionIds);
        }
    }
}
