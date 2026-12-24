package kg.foodcity.core.modifier;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Доступ к таблице {@code modifier_group}. SQL пишет Spring Data по имени метода. */
public interface ModifierGroupRepository extends JpaRepository<ModifierGroup, Long> {

    /** Группы одного блюда в порядке меню; при равном sort_order — по id, чтобы список не «прыгал». */
    List<ModifierGroup> findAllByDishIdOrderBySortOrderAscIdAsc(Long dishId);

    /** Группы сразу нескольких блюд — один запрос на весь список блюд, а не по запросу на каждое. */
    List<ModifierGroup> findAllByDishIdInOrderBySortOrderAscIdAsc(Collection<Long> dishIds);
}
