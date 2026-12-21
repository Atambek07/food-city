package kg.foodcity.core.auth.dto;

import kg.foodcity.core.auth.AppUser;
import kg.foodcity.core.auth.Role;

/** Профиль (схема {@code User}). Хэш пароля наружу не отдаём. */
public record UserResponse(Long id, String phone, String email, String name, Role role, Long venueId, Long hallId,
        boolean active, String lang) {

    public static UserResponse from(AppUser user) {
        return new UserResponse(user.getId(), user.getPhone(), user.getEmail(), user.getName(), user.getRole(),
                user.getVenueId(), user.getHallId(), user.isActive(), user.getLang());
    }
}
