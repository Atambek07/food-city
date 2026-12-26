package kg.foodcity.core.seed.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.modifier.ModifierType;

/**
 * Группа модификаторов блюда демо-меню вместе с вариантами («Каша», «Объём», «Добавки к чаю»).
 * Правила, которые связывают несколько полей, — те же, что проверяет ModifierGroupService у группы менеджера (BK-05).
 * Порядок групп и вариантов — как в файле.
 */
public record SeedModifierGroup(
        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        // неизвестное значение, например ONE, Jackson не прочитает
        @NotNull(message = "Укажите тип: SINGLE или MULTI") ModifierType type,

        @Min(value = 0, message = "minSelect — не меньше 0") int minSelect,

        @Min(value = 1, message = "maxSelect — не меньше 1") int maxSelect,

        boolean required,

        @NotEmpty(message = "В группе нет вариантов")
        List<@NotNull(message = "Пустой вариант") @Valid SeedOption> options) {

    @AssertTrue(message = "В группе SINGLE гость выбирает один вариант: maxSelect должен быть 1")
    public boolean isSingleChoosesOne() {
        return type != ModifierType.SINGLE || maxSelect == 1;
    }

    @AssertTrue(message = "minSelect не может быть больше maxSelect")
    public boolean isMinNotAboveMax() {
        return minSelect <= maxSelect;
    }

    @AssertTrue(message = "Обязательная группа: minSelect должен быть не меньше 1")
    public boolean isRequiredChoosesSomething() {
        return !required || minSelect >= 1;
    }
}
