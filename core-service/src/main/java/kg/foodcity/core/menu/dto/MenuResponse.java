package kg.foodcity.core.menu.dto;

import java.util.List;
import kg.foodcity.core.venue.dto.VenueResponse;

/**
 * Меню точки для гостя одним ответом (схема {@code Menu} контракта): точка → категории → блюда → модификаторы.
 *
 * @param venue      точка — как в {@code GET /api/venues}
 * @param categories категории в порядке sort_order (при равном — по id)
 * @param combos     комбо — этап 2 (задача Атамбека AT-14), пока всегда пустой список {@code []}
 */
public record MenuResponse(VenueResponse venue, List<MenuCategoryResponse> categories, List<Object> combos) {
}
