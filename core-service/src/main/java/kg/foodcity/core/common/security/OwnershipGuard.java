package kg.foodcity.core.common.security;

import kg.foodcity.core.common.error.ForbiddenException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Проверка владения (ТЗ §4): повар и менеджер работают только со своей точкой. Роль проверяет SecurityConfig
 * по пути, а точку объекта — этот компонент, одной строкой в сервисе:
 * <pre>{@code
 * Dish dish = getDish(id);
 * ownershipGuard.checkVenue(dish.getVenueId());   // чужая точка → 403
 * }</pre>
 * При создании объекта точку берём не из запроса, а из токена: {@code ownershipGuard.currentVenueId()}.
 */
@Component
public class OwnershipGuard {

    public void checkVenue(Long venueId) {
        if (venueId == null || !venueId.equals(currentVenueId())) {
            throw new ForbiddenException("Это объект другой точки");
        }
    }

    /** Точка текущего сотрудника из токена; нет точки (не повар и не менеджер) → 403. */
    public Long currentVenueId() {
        Number venueId = currentJwt().getClaim("venueId");
        if (venueId == null) {
            throw new ForbiddenException("У пользователя нет своей точки");
        }
        return venueId.longValue();
    }

    private static Jwt currentJwt() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            return jwt;
        }
        throw new ForbiddenException("Нужен вход сотрудника точки");
    }
}
