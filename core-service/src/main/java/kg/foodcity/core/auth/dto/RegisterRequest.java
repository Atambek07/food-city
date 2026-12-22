package kg.foodcity.core.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Регистрация клиента (схема {@code RegisterRequest}, docs/openapi/core.yaml). */
public record RegisterRequest(
        @NotBlank(message = "Укажите телефон")
        @Pattern(regexp = "\\+996\\d{9}", message = "Телефон в формате +996XXXXXXXXX")
        String phone,

        @NotBlank(message = "Укажите имя") @Size(max = 100, message = "Имя длиннее 100 символов")
        String name,

        @Email(message = "Неверный email") String email,

        // 72 — предел BCrypt: длиннее он молча обрезает
        @NotBlank(message = "Укажите пароль") @Size(min = 8, max = 72, message = "Пароль от 8 до 72 символов")
        String password,

        @Pattern(regexp = "kg|ru", message = "Язык kg или ru") String lang) {
}
