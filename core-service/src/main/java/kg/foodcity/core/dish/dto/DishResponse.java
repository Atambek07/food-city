package kg.foodcity.core.dish.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.modifier.dto.ModifierGroupResponse;

/**
 * Блюдо в ответе API (схема {@code Dish} из контракта BK-04). Имена компонентов = имена полей JSON.
 *
 * @param price          строкой "350.00", а не числом: JavaScript хранит числа как double и может потерять копейки
 * @param modifierGroups группы модификаторов блюда с вариантами (BK-05), в порядке меню; нет групп — пустой список
 */
public record DishResponse(
        Long id,
        Long venueId,
        Long categoryId,
        LocalizedText name,
        LocalizedText description,
        LocalizedText ingredients,
        List<String> allergens,
        boolean isNew,
        boolean isRecommended,
        String imageUrl,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal price,
        String weight,
        int prepMinutes,
        List<String> tags,
        boolean available,
        @JsonFormat(pattern = "HH:mm") LocalTime availableFrom,
        @JsonFormat(pattern = "HH:mm") LocalTime availableTo,
        Long version,
        List<ModifierGroupResponse> modifierGroups) {

    public static DishResponse from(Dish dish, List<ModifierGroupResponse> modifierGroups) {
        return new DishResponse(
                dish.getId(),
                dish.getVenueId(),
                dish.getCategoryId(),
                new LocalizedText(dish.getNameKg(), dish.getNameRu()),
                LocalizedText.ofNullable(dish.getDescriptionKg(), dish.getDescriptionRu()),
                LocalizedText.ofNullable(dish.getIngredientsKg(), dish.getIngredientsRu()),
                List.copyOf(dish.getAllergens()),
                dish.isNewDish(),
                dish.isRecommended(),
                dish.getImageUrl(),
                dish.getPrice(),
                dish.getWeight(),
                dish.getPrepMinutes(),
                List.copyOf(dish.getTags()),
                dish.isAvailable(),
                dish.getAvailableFrom(),
                dish.getAvailableTo(),
                dish.getVersion(),
                List.copyOf(modifierGroups));
    }

    /** Та же карточка, но {@code available = false}: гость не может заказать блюдо (#116, меню гостя). */
    public DishResponse unavailable() {
        return new DishResponse(id, venueId, categoryId, name, description, ingredients, allergens, isNew,
                isRecommended, imageUrl, price, weight, prepMinutes, tags, false, availableFrom, availableTo, version,
                modifierGroups);
    }
}
