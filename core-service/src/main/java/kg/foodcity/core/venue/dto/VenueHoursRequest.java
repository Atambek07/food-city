package kg.foodcity.core.venue.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Один день в теле {@code PUT .../venues/{id}/hours} (схема {@code VenueHours} в контракте BK-08).
 * Время — строка «HH:mm», как в ответе: открытие 00:00–23:59, закрытие то же или ровно «24:00» (до полуночи).
 * Что закрытие позже открытия и что дни не повторяются, проверяет {@link ValidWeek} на всём массиве.
 */
public record VenueHoursRequest(
        @NotNull(message = "Укажите день недели")
        @Min(value = 1, message = "День недели — от 1 (понедельник) до 7 (воскресенье)")
        @Max(value = 7, message = "День недели — от 1 (понедельник) до 7 (воскресенье)")
        Integer dayOfWeek,

        @NotNull(message = "Укажите время открытия")
        @Pattern(regexp = OPEN_TIME, message = "Время открытия — ЧЧ:ММ от 00:00 до 23:59")
        String openTime,

        @NotNull(message = "Укажите время закрытия")
        @Pattern(regexp = CLOSE_TIME, message = "Время закрытия — ЧЧ:ММ от 00:00 до 23:59 или 24:00")
        String closeTime) {

    /** Формат времени из контракта {@code ^([01]\d|2[0-3]):[0-5]\d$}; @Pattern сверяет строку целиком. */
    public static final String OPEN_TIME = "([01]\\d|2[0-3]):[0-5]\\d";

    /** То же или ровно «24:00». Открываться в 24:00 нельзя: это уже начало следующего дня. */
    public static final String CLOSE_TIME = OPEN_TIME + "|24:00";
}
