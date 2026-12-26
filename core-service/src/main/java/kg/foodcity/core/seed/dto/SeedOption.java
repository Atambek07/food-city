package kg.foodcity.core.seed.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import kg.foodcity.core.common.i18n.LocalizedText;

/** Вариант группы модификаторов демо-меню; доплата — как в форме варианта (ModifierOptionRequest, BK-05). */
public record SeedOption(
        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        // 0 — выбор без доплаты (вкус каши); 340 — «1 кг» боорсоков к цене за 200 г
        @NotNull(message = "Укажите доплату (0 — без доплаты)")
        @DecimalMin(value = "0.00", message = "Доплата не может быть отрицательной")
        @Digits(integer = 8, fraction = 2, message = "Доплата — до 99999999.99, не больше 2 знаков после точки")
        BigDecimal priceDelta) {
}
