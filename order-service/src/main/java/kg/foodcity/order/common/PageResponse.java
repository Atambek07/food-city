package kg.foodcity.order.common;

import java.util.List;
import org.springframework.data.domain.Page;

/**
 * Страница списка для любого ответа с постраничной выдачей (ЛР 5): {@code page} с нуля, {@code totalPages} = 0, если
 * ничего не нашлось. Поля совпадают со схемами страниц контракта ({@code DishPage}, {@code OrderPage}).
 */
public record PageResponse<T>(List<T> items, int page, int totalPages, long totalElements) {

    /** Номер и счётчики — из {@link Page} репозитория, {@code items} — уже переведённые в DTO. */
    public static <T> PageResponse<T> of(Page<?> page, List<T> items) {
        return new PageResponse<>(List.copyOf(items), page.getNumber(), page.getTotalPages(), page.getTotalElements());
    }
}
