package kg.foodcity.order.common.security;

import kg.foodcity.order.common.error.ForbiddenException;
import org.springframework.security.oauth2.jwt.Jwt;

/** Админ этажа ({@code FLOOR_ADMIN}, решение 29.12) работает только со своим залом; общий админ — со всеми. */
public final class HallScope {

    private HallScope() {
    }

    public static void check(Jwt user, Long hallId) {
        if (!"FLOOR_ADMIN".equals(user.getClaimAsString("role"))) {
            return;
        }
        Number own = user.getClaim("hallId");
        if (own == null || hallId == null || own.longValue() != hallId) {
            throw new ForbiddenException("Это не ваш этаж");
        }
    }
}
