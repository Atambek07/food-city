package kg.foodcity.core.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Менеджер точки: добавить или изменить повара (схема {@code CookRequest}, docs/openapi/core.yaml).
 * Роль ({@code COOK}) и точку (из токена менеджера) задаёт сервер. Правила полей — как у {@link UserRequest}.
 */
public record CookRequest(
        @NotBlank(message = "Укажите телефон")
        @Pattern(regexp = "\\+996\\d{9}", message = "Телефон в формате +996XXXXXXXXX")
        String phone,

        @NotBlank(message = "Укажите имя") @Size(max = 100, message = "Имя длиннее 100 символов")
        String name,

        @Email(message = "Неверный email") String email,

        @Size(min = 8, max = 72, message = "Пароль от 8 до 72 символов") String password,

        Boolean active,

        @Pattern(regexp = "kg|ru", message = "Язык kg или ru") String lang) {
}
