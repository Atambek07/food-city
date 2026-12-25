package kg.foodcity.core.dish;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Доступ к таблице {@code dish}. SQL пишет Spring Data по имени метода. */
public interface DishRepository extends JpaRepository<Dish, Long> {

    /** Все блюда точки, сгруппированные по категориям. */
    List<Dish> findAllByVenueIdOrderByCategoryIdAscIdAsc(Long venueId);

    /** Блюда одной категории точки (venueId в условии: чужую точку фильтр не покажет). */
    List<Dish> findAllByVenueIdAndCategoryIdOrderByIdAsc(Long venueId, Long categoryId);

    /** Есть ли в категории блюда — такую категорию удалять нельзя (409). */
    boolean existsByCategoryId(Long categoryId);
}
