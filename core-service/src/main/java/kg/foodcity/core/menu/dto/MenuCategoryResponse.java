package kg.foodcity.core.menu.dto;

import java.util.List;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.Station;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.dish.dto.DishResponse;

/**
 * Категория в меню гостя (схема {@code MenuCategory} контракта): те же поля, что у {@code Category}, плюс её блюда.
 *
 * @param dishes блюда категории в порядке id (своего порядка у блюда нет — решение Атамбека по BK-06);
 *               пустая категория приходит с {@code dishes: []}, показывать ли её — решает фронт
 */
public record MenuCategoryResponse(
        Long id,
        Long venueId,
        LocalizedText name,
        Station station,
        int sortOrder,
        List<DishResponse> dishes) {

    public static MenuCategoryResponse from(Category category, List<DishResponse> dishes) {
        return new MenuCategoryResponse(
                category.getId(),
                category.getVenueId(),
                new LocalizedText(category.getNameKg(), category.getNameRu()),
                category.getStation(),
                category.getSortOrder(),
                // копия: ответ лежит в кэше меню, его нельзя менять снаружи
                List.copyOf(dishes));
    }
}
