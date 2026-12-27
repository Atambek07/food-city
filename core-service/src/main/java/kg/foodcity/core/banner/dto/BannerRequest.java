package kg.foodcity.core.banner.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import kg.foodcity.core.common.i18n.LocalizedText;

/**
 * Тело запроса на создание и изменение баннера (админка), схема {@code BannerRequest} в контракте BK-11.
 * Время — ISO-8601 с часовым поясом, например {@code 2026-12-25T10:00:00+06:00}. Пустые {@code startsAt} /
 * {@code endsAt} — без ограничения с этой стороны. Конец не позже начала → 400 у поля {@code endsAt}
 * ({@link BannerPeriod}).
 */
@BannerPeriod
public record BannerRequest(
        // @Valid — проверить и поля внутри (kg, ru), а не только что объект есть
        @NotNull(message = "Укажите заголовок") @Valid LocalizedText title,

        // картинку файлом не загружаем: только ссылка (вопрос в карточке BK-11); предел длины — как у логотипа точки
        @NotBlank(message = "Укажите ссылку на картинку")
        @Size(max = 500, message = "Ссылка длиннее 500 символов") String imageUrl,

        @Size(max = 500, message = "Ссылка длиннее 500 символов") String link,

        OffsetDateTime startsAt,

        OffsetDateTime endsAt,

        // примитив: поле не пришло в JSON → 0, как DEFAULT в таблице
        @PositiveOrZero(message = "Порядок не может быть отрицательным") int sortOrder) {
}
