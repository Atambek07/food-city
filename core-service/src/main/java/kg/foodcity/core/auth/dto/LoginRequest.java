package kg.foodcity.core.auth.dto;

import jakarta.validation.constraints.NotBlank;

/** Вход по телефону и паролю (решение AT-03 №3). */
public record LoginRequest(
        @NotBlank(message = "Укажите телефон") String phone,
        @NotBlank(message = "Укажите пароль") String password) {
}
