package kg.foodcity.core.dish.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.dish.Dish;

/**
 * Блюдо в ответе API (схема {@code Dish} из контракта BK-04). Имена компонентов = имена полей JSON.
 *
 * @param price          строкой "350.00", а не числом: JavaScript хранит числа как double и может потерять копейки
 * @param modifierGroups пока всегда пустой список — модификаторы появятся в BK-05
 */
public record DishResponse(
        Long id,
        Long venueId,
        Long categoryId,
        LocalizedText name,
        LocalizedText description,
        String imageUrl,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal price,
        String weight,
        int prepMinutes,
        List<String> tags,
        boolean available,
        @JsonFormat(pattern = "HH:mm") LocalTime availableFrom,
        @JsonFormat(pattern = "HH:mm") LocalTime availableTo,
        Long version,
        List<Object> modifierGroups) {

    public static DishResponse from(Dish dish) {
        return new DishResponse(
                dish.getId(),
                dish.getVenueId(),
                dish.getCategoryId(),
                new LocalizedText(dish.getNameKg(), dish.getNameRu()),
                LocalizedText.ofNullable(dish.getDescriptionKg(), dish.getDescriptionRu()),
                dish.getImageUrl(),
                dish.getPrice(),
                dish.getWeight(),
                dish.getPrepMinutes(),
                List.copyOf(dish.getTags()),
                dish.isAvailable(),
                dish.getAvailableFrom(),
                dish.getAvailableTo(),
                dish.getVersion(),
                List.of()); // BK-05: здесь будут группы модификаторов блюда
    }
}
