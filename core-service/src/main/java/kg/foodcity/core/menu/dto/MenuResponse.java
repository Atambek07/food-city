package kg.foodcity.core.menu.dto;

import java.util.List;
import kg.foodcity.core.combo.dto.ComboResponse;
import kg.foodcity.core.venue.dto.VenueResponse;

/**
 * Меню точки для гостя одним ответом (схема {@code Menu} контракта): точка → категории → блюда → модификаторы.
 *
 * @param venue      точка — как в {@code GET /api/venues}
 * @param categories категории в порядке sort_order (при равном — по id)
 * @param combos     комбо точки, видимые сейчас (AT-14a)
 */
public record MenuResponse(VenueResponse venue, List<MenuCategoryResponse> categories, List<ComboResponse> combos) {
}
