package kg.foodcity.order.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.OrderType;
import kg.foodcity.order.order.PaymentMethod;

/**
 * Предзаказ к брони от core (схема {@code PreorderRequest} в order.yaml, AT-10b). Согласие на обработку данных
 * гость дал в форме брони (core хранит {@code consent_at}), поэтому здесь его нет.
 */
public record PreorderRequest(
        @NotNull @Positive Long reservationId,
        @NotNull(message = "Укажите время предзаказа") OffsetDateTime scheduledAt,
        Long customerId,
        @NotBlank(message = "Укажите имя") @Size(max = 100, message = "Имя длиннее 100 символов") String customerName,
        @NotNull(message = "Укажите телефон")
        @Pattern(regexp = "^\\+996\\d{9}$", message = "Телефон в формате +996XXXXXXXXX")
        String phone,
        Lang lang,
        @NotNull(message = "Выберите способ оплаты") PaymentMethod paymentMethod,
        @Size(max = 20, message = "Номер стола длиннее 20 символов") String tableNumber,
        @NotEmpty(message = "Корзина пуста") @Size(max = 100, message = "Слишком много позиций")
        List<@NotNull @Valid CartItem> items) {

    /** Та же корзина, что у заказа гостя: расчёт и снимок цен общие (QuoteService, OrderService#persist). */
    public CreateOrderRequest toCart() {
        return new CreateOrderRequest(OrderType.PREORDER, null, null, scheduledAt, null, items, null, null,
                customerName, phone, paymentMethod, lang, null, true);
    }
}
