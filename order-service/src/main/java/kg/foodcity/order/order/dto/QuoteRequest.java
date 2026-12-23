package kg.foodcity.order.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.order.order.OrderType;

/**
 * Корзина и условия для расчёта (схема {@code QuoteRequest} в order.yaml). Какие поля обязательны для типа
 * заказа ({@code DINE_IN} — стол, {@code PREORDER} — время, {@code DELIVERY} — адрес), проверяет QuoteService.
 */
public record QuoteRequest(
        @NotNull(message = "Укажите тип заказа") OrderType type,
        @Pattern(regexp = TOKEN, message = "Неверный QR стола") String tableQrToken,
        Boolean serveToTable,
        OffsetDateTime scheduledAt,
        @Valid DeliveryAddress delivery,
        @NotEmpty(message = "Корзина пуста") @Size(max = 100, message = "Слишком много позиций")
        List<@NotNull @Valid CartItem> items,
        @Size(max = 50, message = "Промокод длиннее 50 символов") String promoCode,
        BigDecimal pointsToUse) implements CartRequest {

    /** Секретный токен: 24 случайных байта в base64url → 32 символа (common.yaml {@code Token}). */
    public static final String TOKEN = "^[A-Za-z0-9_-]{32}$";
}
