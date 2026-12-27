package kg.foodcity.order.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import kg.foodcity.order.order.OrderType;
import kg.foodcity.order.order.PaymentMethod;

public record ExternalOrderRequest(
        @NotNull(message = "Выберите источник") @Pattern(regexp = "GLOVO|YANDEX", message = "Выберите Glovo или Яндекс") String source,
        @NotBlank(message = "Укажите номер заказа") @Size(max = 64, message = "Номер длиннее 64 символов") String externalRef,
        @NotEmpty(message = "Корзина пуста") @Size(max = 100, message = "Слишком много позиций")
        List<@NotNull @Valid CartItem> items,
        @Size(max = 100, message = "Имя длиннее 100 символов") String customerName,
        @Pattern(regexp = "^\\+996\\d{9}$", message = "Телефон в формате +996XXXXXXXXX") String phone) {

    public ExternalOrderRequest {
        externalRef = externalRef == null ? null : externalRef.strip();
        phone = phone == null || phone.isBlank() ? null : phone.strip();
    }

    public String label() {
        return ("GLOVO".equals(source) ? "Glovo" : "Яндекс") + " №" + externalRef;
    }

    public CreateOrderRequest toCart() {
        String name = customerName == null || customerName.isBlank() ? label() : customerName.strip();
        return new CreateOrderRequest(OrderType.PICKUP, null, null, null, null, items, null, null,
                name, phone, PaymentMethod.AGGREGATOR, null, null, null);
    }
}
