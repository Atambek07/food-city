package kg.foodcity.core.combo.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import kg.foodcity.core.common.i18n.LocalizedText;

/**
 * Тело создания и изменения комбо (схема {@code ComboRequest} core.yaml, AT-14a). Слоты заменяются целиком.
 * Блюда слотов — только своей точки (ТЗ С8), это и пустое окно (from = to) проверяет сервис.
 */
public record ComboRequest(
        @NotNull(message = "Укажите название") @Valid LocalizedText name,

        @NotNull(message = "Укажите цену")
        @DecimalMin(value = "0.01", message = "Цена комбо — больше 0")
        @Digits(integer = 8, fraction = 2, message = "Цена — до 99999999.99, не больше 2 знаков после точки")
        BigDecimal price,

        @JsonFormat(pattern = "HH:mm") LocalTime activeFrom,

        @JsonFormat(pattern = "HH:mm") LocalTime activeTo,

        @Size(max = 500, message = "Ссылка на фото — не длиннее 500 символов") String imageUrl,

        @NotEmpty(message = "Добавьте хотя бы один слот")
        @Size(max = 10, message = "Не больше 10 слотов")
        List<@NotNull @Valid Slot> slots) {

    /** Слот комбо: гость выбирает одно блюдо из {@code dishIds}. {@code id} из контракта игнорируется. */
    public record Slot(
            @NotNull(message = "Укажите название слота") @Valid LocalizedText name,
            int sortOrder,
            @NotEmpty(message = "В слоте должно быть хотя бы одно блюдо")
            @Size(max = 50, message = "Не больше 50 блюд в слоте")
            List<@NotNull Long> dishIds) {
    }
}
