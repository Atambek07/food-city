package kg.foodcity.core.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record RefreshRequest(@NotBlank(message = "Нет refresh-токена") String refreshToken) {
}
