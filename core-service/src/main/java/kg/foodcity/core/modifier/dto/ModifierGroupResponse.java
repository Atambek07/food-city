package kg.foodcity.core.modifier.dto;

import java.util.List;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.modifier.ModifierGroup;
import kg.foodcity.core.modifier.ModifierType;

/**
 * Группа модификаторов в ответе API (схема {@code ModifierGroup} контракта BK-05) — сразу с вариантами,
 * чтобы фронт строил выбор «Каша: рисовая/пшённая/овсяная» одним запросом.
 *
 * @param options варианты в порядке меню (sortOrder, потом id), и в стоп-листе тоже: это админка, не меню гостя
 */
public record ModifierGroupResponse(
        Long id,
        Long dishId,
        LocalizedText name,
        ModifierType type,
        int minSelect,
        int maxSelect,
        boolean required,
        int sortOrder,
        List<ModifierOptionResponse> options) {

    public static ModifierGroupResponse from(ModifierGroup group, List<ModifierOptionResponse> options) {
        return new ModifierGroupResponse(
                group.getId(),
                group.getDishId(),
                new LocalizedText(group.getNameKg(), group.getNameRu()),
                group.getType(),
                group.getMinSelect(),
                group.getMaxSelect(),
                group.isRequired(),
                group.getSortOrder(),
                List.copyOf(options));
    }
}
