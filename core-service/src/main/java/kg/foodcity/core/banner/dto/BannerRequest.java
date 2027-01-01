package kg.foodcity.core.banner.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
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
        @Size(max = 500, message = "Ссылка длиннее 500 символов")
        @Pattern(regexp = URL_PATTERN, message = URL_MESSAGE) String imageUrl,

        // необязательное поле: @Pattern пропускает null сам
        @Size(max = 500, message = "Ссылка длиннее 500 символов")
        @Pattern(regexp = URL_PATTERN, message = URL_MESSAGE) String link,

        OffsetDateTime startsAt,

        OffsetDateTime endsAt,

        // примитив: поле не пришло в JSON → 0, как DEFAULT в таблице
        @PositiveOrZero(message = "Порядок не может быть отрицательным") int sortOrder) {

    /**
     * Только http(s) и пути своего сайта (BK-11a). Фронт кладёт ссылку в {@code href} и {@code src}:
     * {@code javascript:} или {@code data:} там выполнили бы чужой код в браузере гостя (XSS).
     * Путь — один {@code /}, за ним не {@code /} и не {@code \} (#120): {@code //evil.example} и
     * {@code /\evil.example} браузер открывает как чужой сайт. Табуляции нет нигде: браузер выбрасывает её из
     * ссылки, и {@code /<tab>/evil.example} стал бы тем же {@code //evil.example}.
     */
    static final String URL_PATTERN = "^(?!.*\\t)(https?://|/(?![/\\\\])).*";

    static final String URL_MESSAGE = "Ссылка должна начинаться с http://, https:// или /";
}
