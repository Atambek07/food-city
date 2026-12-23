package kg.foodcity.order.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Адрес доставки (ТЗ §6.5, схема {@code DeliveryAddress} в order.yaml). */
public record DeliveryAddress(
        @NotBlank(message = "Укажите улицу и дом") @Size(max = 300, message = "Адрес длиннее 300 символов")
        String address,
        @Size(max = 200, message = "Ориентир длиннее 200 символов") String landmark,
        @Size(max = 20, message = "Подъезд длиннее 20 символов") String entrance,
        @Size(max = 20, message = "Этаж длиннее 20 символов") String floor,
        @Size(max = 20, message = "Квартира длиннее 20 символов") String apartment,
        @Size(max = 500, message = "Комментарий длиннее 500 символов") String comment) {
}
