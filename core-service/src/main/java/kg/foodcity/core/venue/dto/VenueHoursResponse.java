package kg.foodcity.core.venue.dto;

import kg.foodcity.core.venue.VenueHours;

/**
 * Часы работы точки за один день (схема {@code VenueHours} в docs/openapi/core.yaml).
 * Время строкой «HH:mm», а не {@code LocalTime}: 24/7 записывается как 00:00–24:00 (ТЗ §9), а «24:00» в LocalTime нет.
 */
public record VenueHoursResponse(int dayOfWeek, String openTime, String closeTime) {

    /** Entity → DTO: время уже строкой «HH:mm» — так его читает {@link VenueHours} (to_char), «24:00» не теряется. */
    public static VenueHoursResponse from(VenueHours hours) {
        return new VenueHoursResponse(hours.getDayOfWeek(), hours.getOpenTime(), hours.getCloseTime());
    }
}
