package kg.foodcity.core.quote.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Тело {@code POST /internal/quote} (схема {@code InternalQuoteRequest} core.yaml, AT-04b): корзина, момент проверки
 * часов и расписания (сейчас или время предзаказа) и стол из QR для {@code DINE_IN}.
 */
public record InternalQuoteRequest(
        @NotEmpty(message = "Корзина пуста")
        @Size(max = 100, message = "Не больше 100 позиций в заказе")
        List<@Valid @NotNull CartItem> items,

        @NotNull(message = "Укажите момент at") OffsetDateTime at,

        String tableQrToken) {

    /**
     * Позиция корзины (схема {@code CartItem} common.yaml). Цены не приходят — их считает core. Позиция — либо блюдо
     * ({@code dishId} + {@code optionIds}), либо комбо ({@code comboId} + по одному блюду на слот в {@code comboItems}).
     */
    public record CartItem(
            Long dishId,

            @NotNull(message = "Укажите количество")
            @Min(value = 1, message = "Количество — от 1")
            @Max(value = 999, message = "Количество — не больше 999")
            Integer qty,

            @Size(max = 50, message = "Не больше 50 вариантов") List<@NotNull Long> optionIds,

            @Size(max = 500, message = "Комментарий — не длиннее 500 символов") String comment,

            Long comboId,

            @Size(max = 10, message = "Не больше 10 слотов") List<@Valid @NotNull ComboItem> comboItems) {

        public CartItem {
            optionIds = optionIds == null ? List.of() : optionIds;
            comboItems = comboItems == null ? List.of() : comboItems;
        }

        @AssertTrue(message = "Укажите блюдо или комбо — что-то одно")
        boolean isDishXorCombo() {
            return (dishId == null) != (comboId == null);
        }
    }

    /** Выбор в слоте комбо: блюдо слота и его варианты. Порядок — как слоты комбо (sortOrder). */
    public record ComboItem(
            @NotNull(message = "Укажите блюдо слота") Long dishId,
            @Size(max = 50, message = "Не больше 50 вариантов") List<@NotNull Long> optionIds) {

        public ComboItem {
            optionIds = optionIds == null ? List.of() : optionIds;
        }
    }
}
