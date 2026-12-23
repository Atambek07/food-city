package kg.foodcity.core.booking.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Заявка на бронь (схема {@code ReservationRequest}, ТЗ §6.6). Ровно одно из {@code tableId}/{@code zoneId} —
 * проверяет сервис (400). Длительность в часах: нет — по умолчанию из настроек.
 */
public record ReservationRequest(
        @NotNull(message = "Укажите дату") LocalDate date,
        @NotNull(message = "Укажите время") LocalTime time,
        @Min(value = 1, message = "Длительность — от 1 ч") Integer durationHours,
        @NotNull(message = "Укажите число гостей") @Min(value = 1, message = "Гостей — от 1") Integer guests,
        @Size(max = 100, message = "Повод — до 100 символов") String occasion,
        @NotBlank(message = "Укажите имя") @Size(max = 100, message = "Имя — до 100 символов") String name,
        @NotNull(message = "Укажите телефон")
        @Pattern(regexp = "^\\+996\\d{9}$", message = "Телефон в формате +996XXXXXXXXX") String phone,
        @Size(max = 500, message = "Комментарий — до 500 символов") String comment,
        Long tableId,
        Long zoneId,
        @Pattern(regexp = "kg|ru", message = "Язык — kg или ru") String lang,
        @Valid Preorder preorder,
        // Согласие на обработку данных обязательно (решение оркестратора по критике дизайна v2)
        @AssertTrue(message = "Нужно согласие на обработку данных") boolean consent) {

    /** Предзаказ еды к приходу (схема {@code ReservationPreorder}). */
    public record Preorder(
            @NotEmpty(message = "Добавьте блюда в предзаказ") List<@Valid CartItem> items,
            @NotNull(message = "Выберите способ оплаты предзаказа") PaymentMethod paymentMethod) {
    }

    public enum PaymentMethod {
        CASH, ONLINE
    }
}
