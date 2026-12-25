package kg.foodcity.order.promo.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import kg.foodcity.order.promo.Promo;

/** Схема {@code PromoRequest} в order.yaml: {@code PERCENT} — value ≤ 100, {@code VENUE} — обязателен venueId. */
public record PromoRequest(
        @NotNull(message = "Укажите код")
        @Pattern(regexp = "^[A-Za-z0-9_-]{3,50}$", message = "Код: 3–50 латинских букв, цифр, _ или -")
        String code,
        @NotNull(message = "Укажите тип") Promo.Type type,
        @NotNull(message = "Укажите значение")
        @DecimalMin(value = "0.01", message = "Значение больше нуля")
        @Digits(integer = 8, fraction = 2, message = "Не больше 2 знаков после запятой")
        BigDecimal value,
        @DecimalMin(value = "0", message = "Минимальная сумма не меньше нуля")
        @Digits(integer = 8, fraction = 2, message = "Не больше 2 знаков после запятой")
        BigDecimal minTotal,
        OffsetDateTime startsAt,
        OffsetDateTime endsAt,
        @Min(value = 1, message = "Лимит не меньше 1") Integer usageLimit,
        @Min(value = 1, message = "Лимит на телефон не меньше 1") Integer perPhoneLimit,
        @NotNull(message = "Укажите область") Promo.Scope scope,
        Long venueId,
        Boolean active) {

    @AssertTrue(message = "Процент не больше 100")
    public boolean isValue() {
        return type != Promo.Type.PERCENT || value == null || value.compareTo(BigDecimal.valueOf(100)) <= 0;
    }

    @AssertTrue(message = "Для промокода точки укажите venueId")
    public boolean isVenueId() {
        return scope != Promo.Scope.VENUE || venueId != null;
    }

    @AssertTrue(message = "Окончание должно быть позже начала")
    public boolean isEndsAt() {
        return startsAt == null || endsAt == null || startsAt.isBefore(endsAt);
    }
}
