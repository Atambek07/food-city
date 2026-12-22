package kg.foodcity.core.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import kg.foodcity.core.common.error.ForbiddenException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class OwnershipGuardTest {

    private final OwnershipGuard guard = new OwnershipGuard();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void ownVenuePassesForeignVenueIs403() {
        loginWith(Jwt.withTokenValue("t").header("alg", "HS256").claim("role", "COOK").claim("venueId", 1L).build());

        assertThatCode(() -> guard.checkVenue(1L)).doesNotThrowAnyException();
        assertThat(guard.currentVenueId()).isEqualTo(1L);
        assertThatThrownBy(() -> guard.checkVenue(2L)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> guard.checkVenue(null)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void userWithoutVenueIs403() {
        loginWith(Jwt.withTokenValue("t").header("alg", "HS256").claim("role", "CASHIER").build());

        assertThatThrownBy(() -> guard.checkVenue(1L)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void anonymousIs403() {
        assertThatThrownBy(() -> guard.checkVenue(1L)).isInstanceOf(ForbiddenException.class);
    }

    private static void loginWith(Jwt jwt) {
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }
}
