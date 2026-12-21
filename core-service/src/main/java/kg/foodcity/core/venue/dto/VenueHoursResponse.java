package kg.foodcity.core.venue.dto;

/**
 * Часы работы точки за один день (схема {@code VenueHours} в docs/openapi/core.yaml).
 * Время строкой «HH:mm», а не {@code LocalTime}: 24/7 записывается как 00:00–24:00 (ТЗ §9), а «24:00» в LocalTime нет.
 */
public record VenueHoursResponse(int dayOfWeek, String openTime, String closeTime) {
}
