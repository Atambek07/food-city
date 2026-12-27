package kg.foodcity.core.seed.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import kg.foodcity.core.category.Station;
import kg.foodcity.core.common.i18n.LocalizedText;

/** Категория демо-меню с блюдами; порядок категорий в меню — как в файле. */
public record SeedCategory(
        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        // null — цеха нет (напитки). Неизвестное значение, например BAR_1, Jackson не прочитает
        Station station,

        @NotEmpty(message = "В категории нет блюд")
        List<@NotNull(message = "Пустое блюдо") @Valid SeedDish> dishes) {
}
