package kg.foodcity.core.modifier.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import kg.foodcity.core.common.i18n.LocalizedText;

/** Тело запроса на создание и изменение варианта модификатора (схема {@code ModifierOptionRequest} контракта BK-05). */
public record ModifierOptionRequest(
        // группа своей точки: нет такой → 400, чужая → 403 (проверяет сервис)
        @NotNull(message = "Укажите группу") Long groupId,

        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        // доплата строкой "30.00" или числом 30; 0 — выбор без доплаты (вкус каши)
        @NotNull(message = "Укажите доплату (0 — без доплаты)")
        @DecimalMin(value = "0.00", message = "Доплата не может быть отрицательной")
        @Digits(integer = 8, fraction = 2, message = "Доплата — до 99999999.99, не больше 2 знаков после точки")
        BigDecimal priceDelta,

        // null или не пришло → true; false — стоп-лист варианта (кончилась мята)
        Boolean available,

        // примитив: поле не пришло в JSON → 0, как DEFAULT в таблице
        int sortOrder) {
}
