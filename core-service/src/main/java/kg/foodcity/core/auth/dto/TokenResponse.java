package kg.foodcity.core.auth.dto;

/** Пара токенов после входа, регистрации и обновления. {@code expiresIn} — срок access в секундах. */
public record TokenResponse(String accessToken, String refreshToken, long expiresIn, UserResponse user) {
}
