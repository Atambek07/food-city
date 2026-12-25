package kg.foodcity.core.dish;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Доступ к таблице {@code dish}. SQL пишет Spring Data по имени метода. */
public interface DishRepository extends JpaRepository<Dish, Long> {

    /** Все блюда точки, сгруппированные по категориям. */
    List<Dish> findAllByVenueIdOrderByCategoryIdAscIdAsc(Long venueId);

    /** Блюда одной категории точки (venueId в условии: чужую точку фильтр не покажет). */
    List<Dish> findAllByVenueIdAndCategoryIdOrderByIdAsc(Long venueId, Long categoryId);

    /** Есть ли в категории блюда — такую категорию удалять нельзя (409). */
    boolean existsByCategoryId(Long categoryId);

    /**
     * Поиск гостя во всех точках (BK-06): название на KG или RU содержит текст без учёта регистра,
     * и у блюда есть <b>все</b> теги фильтра ({@code tags @> ...} — работает GIN-индекс {@code dish_tags_idx}).
     *
     * @param pattern шаблон LIKE: {@code %текст%}, в тексте {@code %}, {@code _} и {@code \} экранированы
     * @param tags    коды тегов через запятую; пустая строка — без фильтра ({@code string_to_array('', ',')} = {})
     */
    @Query(value = """
            SELECT * FROM dish
            WHERE (lower(name_kg) LIKE lower(:pattern) ESCAPE '\\' OR lower(name_ru) LIKE lower(:pattern) ESCAPE '\\')
              AND tags @> string_to_array(:tags, ',')
            ORDER BY id
            """,
            countQuery = """
            SELECT count(*) FROM dish
            WHERE (lower(name_kg) LIKE lower(:pattern) ESCAPE '\\' OR lower(name_ru) LIKE lower(:pattern) ESCAPE '\\')
              AND tags @> string_to_array(:tags, ',')
            """,
            nativeQuery = true)
    Page<Dish> search(@Param("pattern") String pattern, @Param("tags") String tags, Pageable pageable);
}
