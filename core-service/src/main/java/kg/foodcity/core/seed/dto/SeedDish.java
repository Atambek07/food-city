package kg.foodcity.core.seed.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import kg.foodcity.core.common.i18n.LocalizedText;

/**
 * Блюдо демо-меню с группами модификаторов. Проверки цены, веса и времени готовки — как в форме блюда
 * (DishRequest, BK-04).
 */
public record SeedDish(
        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        @NotNull(message = "Укажите цену")
        @DecimalMin(value = "0.00", message = "Цена не может быть отрицательной")
        @Digits(integer = 8, fraction = 2, message = "Цена — до 99999999.99, не больше 2 знаков после точки")
        BigDecimal price,

        // «325/30 г», «0,5 л / 1 л» — строка из таблицы как есть
        @Size(max = 50, message = "Вес или объём — не длиннее 50 символов") String weight,

        @NotNull(message = "Укажите время готовки")
        @Min(value = 1, message = "Время готовки — от 1 минуты")
        Integer prepMinutes,

        List<@NotNull(message = "Пустая группа") @Valid SeedModifierGroup> modifierGroups) {

    /** Поле не пришло в JSON — у блюда нет модификаторов. */
    public SeedDish {
        modifierGroups = modifierGroups == null ? List.of() : modifierGroups;
    }
}
