package kg.foodcity.core.dish.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import kg.foodcity.core.common.i18n.LocalizedText;

/**
 * Тело запроса на создание и изменение блюда (схема {@code DishRequest} из контракта BK-04).
 * Точки здесь нет специально: её берём из токена менеджера. Категория должна быть той же точки — это проверяет сервис.
 * Окно расписания с одинаковыми началом и концом (10:00–10:00) — 400 у поля {@code availableTo}, см. {@link ScheduleWindow}.
 */
@ScheduleWindow
public record DishRequest(
        @NotNull(message = "Укажите категорию") Long categoryId,

        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        // необязательно; но если описание есть — оба языка (проверки внутри LocalizedText)
        @Valid LocalizedText description,

        // строка "350.00" или число 350; numeric(10,2): до 8 цифр до точки и до 2 после
        @NotNull(message = "Укажите цену")
        @DecimalMin(value = "0.00", message = "Цена не может быть отрицательной")
        @Digits(integer = 8, fraction = 2, message = "Цена — до 99999999.99, не больше 2 знаков после точки")
        BigDecimal price,

        // «325/30 г», «0,5 л» — строка без разбора; длину ограничиваем, чтобы не прислали мегабайт текста
        @Size(max = 50, message = "Вес или объём — не длиннее 50 символов") String weight,

        @NotNull(message = "Укажите время готовки")
        @Min(value = 1, message = "Время готовки — от 1 минуты")
        Integer prepMinutes,

        // null или не пришло → пустой список; до 20 тегов. Тег — код латиницей, как в поиске: spicy, vegetarian
        // (решение Атамбека: KG/RU переводит фронт). Три проверки вместе = ^[a-z0-9-]{1,50}$, но у каждой
        // своё сообщение. «Spicy» или «острое» → 400, молча в нижний регистр не переводим.
        @Size(max = 20, message = "Не больше 20 тегов")
        List<@NotEmpty(message = "Тег не может быть пустым")
             @Size(max = 50, message = "Тег — не длиннее 50 символов")
             @Pattern(regexp = "[a-z0-9-]*",
                      message = "Тег — латиница в нижнем регистре, цифры и дефис, например spicy") String> tags,

        // null или не пришло → true (блюдо доступно)
        Boolean available,

        // "08:00"; другой формат Jackson не прочитает → 400
        @JsonFormat(pattern = "HH:mm") LocalTime availableFrom,

        // раньше from — окно через полночь, это можно; равно from — 400 (@ScheduleWindow на всей форме)
        @JsonFormat(pattern = "HH:mm") LocalTime availableTo,

        // обязателен в PUT (проверяет сервис), в POST не нужен
        Long version,

        @Valid LocalizedText ingredients,
        @Size(max = 20, message = "Не больше 20 аллергенов")
        List<@Size(max = 40, message = "Аллерген — не длиннее 40 символов") String> allergens,
        boolean isNew,
        boolean isRecommended) {

    public DishRequest {
        allergens = allergens == null ? List.of() : allergens.stream()
                .filter(java.util.Objects::nonNull)
                .map(String::strip)
                .filter(label -> !label.isEmpty())
                .toList();
    }
}
