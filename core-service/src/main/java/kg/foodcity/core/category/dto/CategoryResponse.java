package kg.foodcity.core.category.dto;

import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.Station;
import kg.foodcity.core.common.i18n.LocalizedText;

/** Категория в ответе API (схема {@code Category} из контракта BK-04). Имена компонентов = имена полей JSON. */
public record CategoryResponse(Long id, Long venueId, LocalizedText name, Station station, int sortOrder) {

    public static CategoryResponse from(Category category) {
        return new CategoryResponse(
                category.getId(),
                category.getVenueId(),
                new LocalizedText(category.getNameKg(), category.getNameRu()),
                category.getStation(),
                category.getSortOrder());
    }
}
