package kg.foodcity.order.courier.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Схема {@code CourierRequest} в order.yaml: тело POST и PUT {@code /api/admin/couriers}.
 * {@code active} не передан — курьер включён (по умолчанию true).
 */
public record CourierRequest(
        @NotBlank(message = "Укажите имя курьера")
        @Size(max = 100, message = "Имя — не длиннее 100 символов")
        String name,

        // Кыргызстан: +996 и 9 цифр, например +996555123456 (ТЗ §6.3)
        @NotNull(message = "Укажите телефон курьера")
        @Pattern(regexp = "^\\+996\\d{9}$", message = "Телефон в формате +996XXXXXXXXX")
        String phone,

        Boolean active) {
}
