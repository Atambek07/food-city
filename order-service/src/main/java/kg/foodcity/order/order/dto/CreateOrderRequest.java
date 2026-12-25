package kg.foodcity.order.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.OrderType;
import kg.foodcity.order.order.PaymentMethod;

/**
 * Оформление заказа (схема {@code CreateOrderRequest} в order.yaml): корзина как в {@link QuoteRequest} + данные
 * гостя. {@code consent} — обязательная галочка согласия на обработку данных (решение 2026-12-22).
 */
public record CreateOrderRequest(
        @NotNull(message = "Укажите тип заказа") OrderType type,
        @Pattern(regexp = QuoteRequest.TOKEN, message = "Неверный QR стола") String tableQrToken,
        Boolean serveToTable,
        OffsetDateTime scheduledAt,
        @Valid DeliveryAddress delivery,
        @NotEmpty(message = "Корзина пуста") @Size(max = 100, message = "Слишком много позиций")
        List<@NotNull @Valid CartItem> items,
        @Size(max = 50, message = "Промокод длиннее 50 символов") String promoCode,
        BigDecimal pointsToUse,
        @NotBlank(message = "Укажите имя") @Size(max = 100, message = "Имя длиннее 100 символов") String customerName,
        // обязателен для гостя; кассир и официант могут не указывать (ТЗ С7) — проверяет OrderService
        @Pattern(regexp = "^\\+996\\d{9}$", message = "Телефон в формате +996XXXXXXXXX")
        String phone,
        @NotNull(message = "Выберите способ оплаты") PaymentMethod paymentMethod,
        Lang lang,
        @Size(max = 500, message = "Комментарий длиннее 500 символов") String comment,
        @NotNull(message = "Нужно согласие на обработку данных")
        @AssertTrue(message = "Нужно согласие на обработку данных")
        Boolean consent) implements CartRequest {
}
