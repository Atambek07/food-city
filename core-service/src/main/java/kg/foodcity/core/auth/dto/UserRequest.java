package kg.foodcity.core.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import kg.foodcity.core.auth.Role;

/**
 * Админка: создать или изменить пользователя (схема {@code UserRequest}, docs/openapi/core.yaml).
 * {@code password} обязателен при создании; при изменении null = пароль не меняется.
 * {@code active} и {@code lang} null = по умолчанию (true и ru) при создании, без изменений при PUT.
 */
public record UserRequest(
        @NotBlank(message = "Укажите телефон")
        @Pattern(regexp = "\\+996\\d{9}", message = "Телефон в формате +996XXXXXXXXX")
        String phone,

        @NotBlank(message = "Укажите имя") @Size(max = 100, message = "Имя длиннее 100 символов")
        String name,

        @Email(message = "Неверный email") String email,

        @Size(min = 8, max = 72, message = "Пароль от 8 до 72 символов") String password,

        @NotNull(message = "Укажите роль") Role role,

        Long venueId,

        Long hallId,

        Boolean active,

        @Pattern(regexp = "kg|ru", message = "Язык kg или ru") String lang) {
}
