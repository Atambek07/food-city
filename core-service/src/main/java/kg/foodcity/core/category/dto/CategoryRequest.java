package kg.foodcity.core.category.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import kg.foodcity.core.category.Station;
import kg.foodcity.core.common.i18n.LocalizedText;

/**
 * Тело запроса на создание и изменение категории (схема {@code CategoryRequest} из контракта BK-04).
 * Точки здесь нет специально: её берём из токена менеджера, чужую точку подставить нельзя.
 */
public record CategoryRequest(
        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        // null — цеха нет (напитки). Неизвестное значение, например BAR_1, Jackson не прочитает → 400
        Station station,

        // Примитив: поле не пришло в JSON → 0, как DEFAULT в таблице
        int sortOrder) {
}
