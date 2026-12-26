package kg.foodcity.core.seed.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.venue.dto.ValidWeek;
import kg.foodcity.core.venue.dto.VenueHoursRequest;

/**
 * Точка из файла {@code seed/menu/<slug>.json} (BK-10): сама точка, неделя часов работы и категории с блюдами.
 * Проверки — как в формах админки и менеджера: ошибка в JSON останавливает загрузку понятным текстом,
 * а не падает в базе. Описания и логотипа в демо-данных нет — они остаются пустыми.
 */
public record SeedVenue(
        @NotBlank(message = "Укажите slug")
        @Pattern(regexp = "[a-z0-9-]{2,50}", message = "slug — 2–50 символов: латинские строчные буквы, цифры и дефис")
        String slug,

        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        @PositiveOrZero(message = "Порядок не может быть отрицательным") int sortOrder,

        // тот же формат дня и те же проверки недели, что у PUT .../venues/{id}/hours (BK-08)
        @NotNull(message = "Укажите часы работы")
        @Size(max = 7, message = "В неделе не больше 7 дней")
        @ValidWeek
        List<@NotNull(message = "Пустой день в расписании") @Valid VenueHoursRequest> hours,

        @NotEmpty(message = "У точки нет категорий")
        List<@NotNull(message = "Пустая категория") @Valid SeedCategory> categories) {
}
