package kg.foodcity.core.hall.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import kg.foodcity.core.common.i18n.LocalizedText;

/**
 * Тело запроса на создание и изменение зала (админка), схема {@code HallRequest} из контракта BK-03.
 * Все проверки формата — здесь аннотациями: в сервис приходят уже корректные данные. id выдаёт БД.
 */
public record HallRequest(
        // @Valid — проверить и поля внутри (kg, ru), а не только что объект есть
        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        // Short, как smallint в таблице: число больше 32767 Jackson не прочитает → 400
        @NotNull(message = "Укажите этаж") @Min(value = 1, message = "Этаж — от 1") Short floor,

        // Примитив: поле не пришло в JSON → false, как DEFAULT в таблице
        boolean bookable) {
}
