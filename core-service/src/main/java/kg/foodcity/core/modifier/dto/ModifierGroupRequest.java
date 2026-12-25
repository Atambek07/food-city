package kg.foodcity.core.modifier.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.modifier.ModifierType;

/**
 * Тело запроса на создание и изменение группы модификаторов (схема {@code ModifierGroupRequest} контракта BK-05).
 * Здесь — проверки отдельных полей. Правила структуры (SINGLE → max 1, min ≤ max, обязательная → min ≥ 1)
 * связывают несколько полей, их проверяет сервис.
 */
public record ModifierGroupRequest(
        // блюдо своей точки: нет такого → 400, чужое → 403 (проверяет сервис)
        @NotNull(message = "Укажите блюдо") Long dishId,

        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        // неизвестное значение, например ONE, Jackson не прочитает → 400
        @NotNull(message = "Укажите тип: SINGLE или MULTI") ModifierType type,

        @NotNull(message = "Укажите minSelect")
        @Min(value = 0, message = "minSelect — не меньше 0")
        Integer minSelect,

        @NotNull(message = "Укажите maxSelect")
        @Min(value = 1, message = "maxSelect — не меньше 1")
        Integer maxSelect,

        @NotNull(message = "Укажите, обязательна ли группа") Boolean required,

        // примитив: поле не пришло в JSON → 0, как DEFAULT в таблице
        int sortOrder) {
}
