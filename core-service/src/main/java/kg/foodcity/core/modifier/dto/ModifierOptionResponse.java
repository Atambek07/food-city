package kg.foodcity.core.modifier.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.modifier.ModifierOption;

/**
 * Вариант модификатора в ответе API (схема {@code ModifierOption} контракта BK-05).
 *
 * @param priceDelta строкой "30.00", а не числом — как цена блюда, чтобы JavaScript не потерял копейки
 */
public record ModifierOptionResponse(
        Long id,
        Long groupId,
        LocalizedText name,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal priceDelta,
        boolean available,
        int sortOrder) {

    public static ModifierOptionResponse from(ModifierOption option) {
        return new ModifierOptionResponse(
                option.getId(),
                option.getGroupId(),
                new LocalizedText(option.getNameKg(), option.getNameRu()),
                option.getPriceDelta(),
                option.isAvailable(),
                option.getSortOrder());
    }
}
