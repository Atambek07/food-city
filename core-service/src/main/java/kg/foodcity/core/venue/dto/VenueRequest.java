package kg.foodcity.core.venue.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import kg.foodcity.core.common.i18n.LocalizedText;

/**
 * Тело запроса на создание и изменение точки (админка), схема {@code VenueRequest} в docs/openapi/core.yaml.
 * Все проверки формата — здесь аннотациями: в сервис приходят уже корректные данные.
 * id и рейтинга нет специально: id выдаёт БД, рейтинг считает order-service.
 */
public record VenueRequest(
        @NotBlank(message = "Укажите slug")
        @Pattern(regexp = "[a-z0-9-]{2,50}",
                message = "2–50 символов: латинские строчные буквы, цифры и дефис, например tez-tez-pizza")
        String slug,

        // @Valid — проверить и поля внутри (kg, ru), а не только что объект есть
        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        @Valid LocalizedText description,

        @Size(max = 500, message = "Ссылка длиннее 500 символов") String logoUrl,

        @Size(max = 500, message = "Ссылка длиннее 500 символов") String coverUrl,

        // Примитивы: поле не пришло в JSON → false / 0, как DEFAULT в таблице
        boolean isPaused,

        @PositiveOrZero(message = "Порядок не может быть отрицательным") int sortOrder) {
}
