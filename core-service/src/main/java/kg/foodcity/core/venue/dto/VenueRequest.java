package kg.foodcity.core.venue.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import kg.foodcity.core.common.i18n.LocalizedText;

/**
 * Тело запроса на создание и изменение точки (админка).
 * Все проверки формата — здесь аннотациями: в сервис приходят уже корректные данные.
 * id и рейтинга нет специально: id выдаёт БД, рейтинг считает order-service.
 */
public record VenueRequest(
        @NotBlank(message = "Укажите slug")
        @Pattern(regexp = "[a-z0-9]+(-[a-z0-9]+)*",
                message = "Только латинские строчные буквы, цифры и дефис: tez-tez-pizza")
        String slug,

        // @Valid — проверить и поля внутри (kg, ru), а не только что объект есть
        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        @Valid LocalizedText description,

        String logoUrl,

        String coverUrl,

        // Примитивы: поле не пришло в JSON → false / 0, как DEFAULT в таблице
        boolean paused,

        int sortOrder) {
}
