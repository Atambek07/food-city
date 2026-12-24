package kg.foodcity.core.modifier;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import kg.foodcity.core.modifier.dto.ModifierGroupResponse;
import kg.foodcity.core.modifier.dto.ModifierOptionResponse;
import org.springframework.stereotype.Component;

/**
 * Собирает группы модификаторов вместе с вариантами для ответа API — и для блюда ({@code Dish.modifierGroups}),
 * и для эндпоинтов групп. Грузит пачкой: на список из 30 блюд — два запроса (группы, варианты), а не 30 + N.
 * Проверку владения не делает: её делает сервис до вызова.
 */
@Component
public class ModifierLoader {

    private final ModifierGroupRepository groupRepository;
    private final ModifierOptionRepository optionRepository;

    public ModifierLoader(ModifierGroupRepository groupRepository, ModifierOptionRepository optionRepository) {
        this.groupRepository = groupRepository;
        this.optionRepository = optionRepository;
    }

    /** Группы одного блюда с вариантами, в порядке меню. */
    public List<ModifierGroupResponse> forDish(Long dishId) {
        return withOptions(groupRepository.findAllByDishIdOrderBySortOrderAscIdAsc(dishId));
    }

    /** Группы нескольких блюд: ключ — id блюда. Блюда без групп в карте нет. */
    public Map<Long, List<ModifierGroupResponse>> forDishes(Collection<Long> dishIds) {
        if (dishIds.isEmpty()) {
            return Map.of();
        }
        // groupingBy с LinkedHashMap и toList сохраняет порядок групп внутри блюда (sortOrder, id)
        return withOptions(groupRepository.findAllByDishIdInOrderBySortOrderAscIdAsc(dishIds)).stream()
                .collect(Collectors.groupingBy(ModifierGroupResponse::dishId, LinkedHashMap::new, Collectors.toList()));
    }

    /** Одна группа с вариантами. */
    public ModifierGroupResponse forGroup(ModifierGroup group) {
        List<ModifierOptionResponse> options = optionRepository.findAllByGroupIdOrderBySortOrderAscIdAsc(group.getId())
                .stream().map(ModifierOptionResponse::from).toList();
        return ModifierGroupResponse.from(group, options);
    }

    private List<ModifierGroupResponse> withOptions(List<ModifierGroup> groups) {
        if (groups.isEmpty()) {
            return List.of();
        }
        Map<Long, List<ModifierOptionResponse>> optionsByGroup = optionRepository
                .findAllByGroupIdInOrderBySortOrderAscIdAsc(groups.stream().map(ModifierGroup::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(ModifierOption::getGroupId, LinkedHashMap::new,
                        Collectors.mapping(ModifierOptionResponse::from, Collectors.toList())));
        return groups.stream()
                .map(group -> ModifierGroupResponse.from(group, optionsByGroup.getOrDefault(group.getId(), List.of())))
                .toList();
    }
}
