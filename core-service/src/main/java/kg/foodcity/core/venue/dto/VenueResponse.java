package kg.foodcity.core.venue.dto;

import java.math.BigDecimal;
import java.util.List;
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
        boolean isOpenNow,
        int sortOrder,
        BigDecimal ratingAvg,
        int ratingCount,
        List<VenueHoursResponse> hours) {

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
                // shortcut: часов работы ещё нет (таблица venue_hours — BK-08), поэтому «открыто» = «не на паузе»
                // и hours пустой; после BK-08 считать по расписанию в Asia/Bishkek
                !venue.isPaused(),
                venue.getSortOrder(),
                venue.getRatingAvg(),
                venue.getRatingCount(),
                List.of());
    }
}
