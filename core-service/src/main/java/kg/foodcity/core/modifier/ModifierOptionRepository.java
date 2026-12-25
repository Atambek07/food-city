package kg.foodcity.core.modifier;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** Доступ к таблице {@code modifier_option}. SQL пишет Spring Data по имени метода, кроме сброса стоп-листа. */
public interface ModifierOptionRepository extends JpaRepository<ModifierOption, Long> {

    /** Варианты одной группы в порядке меню; при равном sort_order — по id. */
    List<ModifierOption> findAllByGroupIdOrderBySortOrderAscIdAsc(Long groupId);

    /** Варианты сразу нескольких групп — один запрос вместо запроса на каждую группу. */
    List<ModifierOption> findAllByGroupIdInOrderBySortOrderAscIdAsc(Collection<Long> groupIds);

    /**
     * Сброс стоп-листа (BK-07): все варианты на стопе снова доступны.
     *
     * @return сколько вариантов вернулось в меню
     */
    @Modifying
    @Query(value = "UPDATE modifier_option SET available = true WHERE available = false", nativeQuery = true)
    int resetStopList();
}
