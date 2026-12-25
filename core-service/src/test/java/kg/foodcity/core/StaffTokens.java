package kg.foodcity.core;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Поддельный JWT сотрудника для MockMvc-тестов: роль (для правил SecurityConfig) и {@code venueId}
 * (для OwnershipGuard). Подпись не проверяется — тестируем наш код, а не выпуск токенов.
 */
public final class StaffTokens {

    private StaffTokens() {
    }

    /** Менеджер точки venueId. */
    public static RequestPostProcessor manager(Long venueId) {
        return staff("VENUE_MANAGER", venueId);
    }

    /** Сотрудник с ролью role; venueId может быть null (роль без своей точки). */
    public static RequestPostProcessor staff(String role, Long venueId) {
        return jwt()
                .jwt(token -> {
                    token.claim("role", role);
                    if (venueId != null) {
                        token.claim("venueId", venueId);
                    }
                })
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
