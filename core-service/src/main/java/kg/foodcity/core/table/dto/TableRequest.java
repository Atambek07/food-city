package kg.foodcity.core.table.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import kg.foodcity.core.table.SeatType;
import kg.foodcity.core.table.TableShape;

/**
 * Тело запроса на создание и изменение стола (админка), схема {@code TableRequest} из контракта BK-03.
 * qrToken в запросе нет специально: его выдаёт сервер, иначе админ мог бы задать угадываемый токен.
 */
public record TableRequest(
        @NotNull(message = "Укажите зал") Long hallId,

        @NotBlank(message = "Укажите номер стола")
        @Size(max = 20, message = "Номер стола — до 20 символов, например 1-07")
        String number,

        @NotNull(message = "Укажите вместимость") @Min(value = 1, message = "Вместимость — от 1") Integer capacity,

        // Примитив: поле не пришло в JSON → false, как DEFAULT в таблице
        boolean bookable,

        // Зона стола (AT-10): должна быть в том же зале; null — без зоны
        Long zoneId,

        // Boolean, а не boolean: поле не пришло → null → по умолчанию true (у примитива было бы false)
        Boolean active,

        // Планировка (R0, ТЗ v1.0 §6.8): всё необязательно, PUT заменяет значения целиком
        SeatType seatType,

        TableShape shape,

        @DecimalMin(value = "0", message = "Координата плана — от 0 до 1000")
        @DecimalMax(value = "1000", message = "Координата плана — от 0 до 1000")
        BigDecimal x,

        @DecimalMin(value = "0", message = "Координата плана — от 0 до 1000")
        @DecimalMax(value = "1000", message = "Координата плана — от 0 до 1000")
        BigDecimal y,

        @Min(value = 0, message = "Поворот — от 0 до 359°") @Max(value = 359, message = "Поворот — от 0 до 359°")
        Integer rotation,

        @Digits(integer = 4, fraction = 2, message = "Размер — до двух знаков после запятой")
        @DecimalMin(value = "0", inclusive = false, message = "Ширина — больше 0 и до 1000")
        @DecimalMax(value = "1000", message = "Ширина — больше 0 и до 1000")
        BigDecimal width,

        @Digits(integer = 4, fraction = 2, message = "Размер — до двух знаков после запятой")
        @DecimalMin(value = "0", inclusive = false, message = "Высота — больше 0 и до 1000")
        @DecimalMax(value = "1000", message = "Высота — больше 0 и до 1000")
        BigDecimal height,

        // DEMO-стол (реальной планировки нет): поле не пришло → false
        Boolean demo) {
}
