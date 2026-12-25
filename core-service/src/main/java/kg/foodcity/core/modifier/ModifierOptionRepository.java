package kg.foodcity.core.modifier;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Доступ к таблице {@code modifier_option}. SQL пишет Spring Data по имени метода. */
public interface ModifierOptionRepository extends JpaRepository<ModifierOption, Long> {

    /** Варианты одной группы в порядке меню; при равном sort_order — по id. */
    List<ModifierOption> findAllByGroupIdOrderBySortOrderAscIdAsc(Long groupId);

    /** Варианты сразу нескольких групп — один запрос вместо запроса на каждую группу. */
    List<ModifierOption> findAllByGroupIdInOrderBySortOrderAscIdAsc(Collection<Long> groupIds);
}
