package kg.foodcity.core.venue.dto;

import java.math.BigDecimal;
import java.util.List;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueHours;

/**
 * Точка в ответе API (схема {@code Venue} в docs/openapi/core.yaml). Record неизменяем, и в JSON попадает ровно
 * то, что перечислено здесь: имена компонентов = имена полей JSON.
 */
public record VenueResponse(
        Long id,
        String slug,
        LocalizedText name,
        LocalizedText description,
        String logoUrl,
        String coverUrl,
        boolean isPaused,
        boolean isOpenNow,
        int sortOrder,
        BigDecimal ratingAvg,
        int ratingCount,
        List<VenueHoursResponse> hours) {

    /**
     * Маппинг entity → DTO в одном месте: добавили колонку — правим только здесь. {@code openNow} считает сервис по
     * часам и времени Бишкека (BK-08), {@code week} — часы точки по порядку дней.
     */
    public static VenueResponse from(Venue venue, List<VenueHours> week, boolean openNow) {
        return new VenueResponse(
                venue.getId(),
                venue.getSlug(),
                new LocalizedText(venue.getNameKg(), venue.getNameRu()),
                LocalizedText.ofNullable(venue.getDescriptionKg(), venue.getDescriptionRu()),
                venue.getLogoUrl(),
                venue.getCoverUrl(),
                venue.isPaused(),
                openNow,
                venue.getSortOrder(),
                venue.getRatingAvg(),
                venue.getRatingCount(),
                week.stream().map(VenueHoursResponse::from).toList());
    }
}
