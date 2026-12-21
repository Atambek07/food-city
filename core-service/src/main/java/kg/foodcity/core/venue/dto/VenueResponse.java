package kg.foodcity.core.venue.dto;

import java.math.BigDecimal;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.venue.Venue;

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
        int sortOrder,
        BigDecimal ratingAvg,
        int ratingCount) {

    /** Маппинг entity → DTO в одном месте: добавили колонку — правим только здесь. */
    public static VenueResponse from(Venue venue) {
        return new VenueResponse(
                venue.getId(),
                venue.getSlug(),
                new LocalizedText(venue.getNameKg(), venue.getNameRu()),
                LocalizedText.ofNullable(venue.getDescriptionKg(), venue.getDescriptionRu()),
                venue.getLogoUrl(),
                venue.getCoverUrl(),
                venue.isPaused(),
                venue.getSortOrder(),
                venue.getRatingAvg(),
                venue.getRatingCount());
    }
}
