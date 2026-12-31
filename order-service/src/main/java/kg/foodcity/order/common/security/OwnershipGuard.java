package kg.foodcity.order.common.security;

import kg.foodcity.order.common.error.ForbiddenException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Проверка владения (ТЗ §4) по данным из токена: повар и менеджер — своя точка, официант — свой зал.
 * Пример в сервисе кухни: {@code ownershipGuard.checkVenue(venueOrder.getVenueId());} — чужая точка → 403.
 * Копия идеи OwnershipGuard из core-service, плюс зал официанта.
 */
// имя задано явно: на него ссылается @PreAuthorize("@ownershipGuard...") — и при @Import в тестах-срезах
@Component("ownershipGuard")
public class OwnershipGuard {

    public void checkVenue(Long venueId) {
        if (venueId == null || !venueId.equals(claim("venueId", "У пользователя нет своей точки"))) {
            throw new ForbiddenException("Это заказ другой точки");
        }
    }

    public void checkHall(Long hallId) {
        if (hallId == null || !hallId.equals(claim("hallId", "У официанта не указан зал"))) {
            throw new ForbiddenException("Это стол другого зала");
        }
    }

    /** Для {@code @PreAuthorize}: точка из токена совпадает с {@code venueId}; без точки или без входа — false. */
    public boolean isOwnVenue(Long venueId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return venueId != null && auth != null && auth.getPrincipal() instanceof Jwt jwt
                && jwt.getClaim("venueId") instanceof Number own && own.longValue() == venueId;
    }

    public Long currentVenueId() {
        return claim("venueId", "У пользователя нет своей точки");
    }

    public Long currentHallId() {
        return claim("hallId", "У официанта не указан зал");
    }

    private static Long claim(String name, String missing) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth != null && auth.getPrincipal() instanceof Jwt jwt)) {
            throw new ForbiddenException("Нужен вход сотрудника");
        }
        Number value = jwt.getClaim(name);
        if (value == null) {
            throw new ForbiddenException(missing);
        }
        return value.longValue();
    }
}
