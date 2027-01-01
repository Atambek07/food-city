package kg.foodcity.core.dish;

import java.time.LocalTime;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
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
     * Названия комбо (по-русски), в слотах которых есть блюдо (#117): такое блюдо удалять нельзя (409). Иначе
     * {@code ON DELETE CASCADE} молча уберёт его из слота, и комбо с пустым слотом пропадёт из меню гостя.
     */
    @Query(value = """
            SELECT DISTINCT c.name_ru FROM combo c
            JOIN combo_slot s ON s.combo_id = c.id
            JOIN combo_slot_dish sd ON sd.slot_id = s.id
            WHERE sd.dish_id = :dishId
            ORDER BY c.name_ru
            """, nativeQuery = true)
    List<String> findComboNamesByDishId(@Param("dishId") Long dishId);

    /**
     * Поиск гостя во всех точках (BK-06): название на KG или RU содержит текст без учёта регистра,
     * и у блюда есть <b>все</b> теги фильтра ({@code tags @> ...} — работает GIN-индекс {@code dish_tags_idx}).
     * Блюда вне своего окна расписания в момент {@code now} не находятся (BK-07) — то же правило, что
     * {@link DishSchedule#isVisibleAt}: пустые границы — весь день; начало входит, конец нет; from > to — через
     * полночь; одна граница — открыто с другой стороны; from = to — не видно. Условие в SQL, а не после запроса:
     * иначе на странице было бы меньше 20 блюд, а {@code totalElements} считал бы и скрытые.
     *
     * @param pattern шаблон LIKE: {@code %текст%}, в тексте {@code %}, {@code _} и {@code \} экранированы
     * @param tags    коды тегов через запятую; пустая строка — без фильтра ({@code string_to_array('', ',')} = {})
     * @param now     текущее время суток по Бишкеку
     */
    @Query(value = "SELECT * FROM dish WHERE " + SEARCH_WHERE + " ORDER BY id",
            countQuery = "SELECT count(*) FROM dish WHERE " + SEARCH_WHERE,
            nativeQuery = true)
    Page<Dish> search(@Param("pattern") String pattern, @Param("tags") String tags, @Param("now") LocalTime now,
            Pageable pageable);

    /**
     * Сброс стоп-листа (BK-07): все блюда на стопе снова доступны. version растёт, как при любом изменении блюда:
     * менеджер, у которого открыта старая форма, получит 409 и не вернёт блюдо на стоп по ошибке.
     *
     * @return сколько блюд вернулось в меню
     */
    @Modifying
    @Query(value = "UPDATE dish SET available = true, version = version + 1 WHERE available = false",
            nativeQuery = true)
    int resetStopList();

    /** Условие поиска — одно для страницы и для подсчёта, чтобы они не разошлись. */
    String SEARCH_WHERE = """
            (lower(name_kg) LIKE lower(:pattern) ESCAPE '\\' OR lower(name_ru) LIKE lower(:pattern) ESCAPE '\\')
            AND tags @> string_to_array(:tags, ',')
            AND (
                (available_from IS NULL AND available_to IS NULL)
                OR (available_to IS NULL AND CAST(:now AS time) >= available_from)
                OR (available_from IS NULL AND CAST(:now AS time) < available_to)
                OR (available_from < available_to
                    AND CAST(:now AS time) >= available_from AND CAST(:now AS time) < available_to)
                OR (available_from > available_to
                    AND (CAST(:now AS time) >= available_from OR CAST(:now AS time) < available_to))
            )
            """;
}
