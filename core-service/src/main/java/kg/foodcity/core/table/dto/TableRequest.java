package kg.foodcity.core.table.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Тело запроса на создание и изменение стола (админка), схема {@code TableRequest} из контракта BK-03.
 * qrToken в запросе нет специально: его выдаёт сервер, иначе админ мог бы задать угадываемый токен.
 */
public record TableRequest(
        @NotNull(message = "Укажите зал") Long hallId,

        @NotBlank(message = "Укажите номер стола")
        @Size(max = 20, message = "Номер стола — до 20 символов, например 1-07")
        String number,

        @NotNull(message = "Укажите вместимость") @Min(value = 1, message = "Вместимость — от 1") Integer capacity,

        // Примитив: поле не пришло в JSON → false, как DEFAULT в таблице
        boolean bookable,

        // Есть в контракте, но колонку zone_id добавит AT-10 вместе с зонами: пока не сохраняем
        Long zoneId,

        // Boolean, а не boolean: поле не пришло → null → по умолчанию true (у примитива было бы false)
        Boolean active) {
}
