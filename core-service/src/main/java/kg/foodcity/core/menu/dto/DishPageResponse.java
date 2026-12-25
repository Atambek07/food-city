package kg.foodcity.core.menu.dto;

import java.util.List;
import kg.foodcity.core.dish.dto.DishResponse;
import org.springframework.data.domain.Page;

/**
 * Страница результатов поиска (схема {@code DishPage} контракта).
 *
 * @param page          номер страницы с 0
 * @param totalPages    сколько всего страниц (ничего не нашли — 0)
 * @param totalElements сколько всего блюд нашлось
 */
public record DishPageResponse(List<DishResponse> items, int page, int totalPages, long totalElements) {

    public static DishPageResponse from(Page<?> page, List<DishResponse> items) {
        return new DishPageResponse(List.copyOf(items), page.getNumber(), page.getTotalPages(), page.getTotalElements());
    }
}
