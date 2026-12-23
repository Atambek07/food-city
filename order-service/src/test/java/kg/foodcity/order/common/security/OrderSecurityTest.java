package kg.foodcity.order.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import kg.foodcity.order.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;

/**
 * order проверяет JWT, выпущенный core: токены здесь подписаны тем же тестовым секретом, что в application.properties.
 * Контроллеров ещё нет: «прошёл защиту» = ответ не 401 и не 403.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OrderSecurityTest {

    private static final String SECRET = "test-only-jwt-secret-at-least-32-bytes-long";

    @Autowired
    MockMvc mvc;

    @Test
    void tokenSignedByCoreSecretIsAccepted() throws Exception {
        mvc.perform(get("/api/kitchen/orders").header("Authorization", bearer(SECRET, "access", "COOK", 900)))
                .andExpect(passesSecurity());
    }

    @Test
    void foreignSignatureExpiredAndRefreshTokensAre401() throws Exception {
        String otherSecret = "another-secret-another-secret-0123456789";
        mvc.perform(get("/api/kitchen/orders").header("Authorization", bearer(otherSecret, "access", "COOK", 900)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("/problems/unauthorized"));
        mvc.perform(get("/api/kitchen/orders").header("Authorization", bearer(SECRET, "access", "COOK", -3600)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/kitchen/orders").header("Authorization", bearer(SECRET, "refresh", "COOK", 900)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/kitchen/orders")).andExpect(status().isUnauthorized());
    }

    @Test
    void roleBoundaries() throws Exception {
        mvc.perform(get("/api/kitchen/orders").with(as("CASHIER"))).andExpect(status().isForbidden());
        // официант уже есть (AT-07): без своего зала OwnershipGuard ответил бы 403, а проверяем здесь фильтр ролей
        mvc.perform(get("/api/waiter/ready").with(as("WAITER").jwt(j -> j.claim("hallId", 1L))))
                .andExpect(passesSecurity());
        mvc.perform(get("/api/waiter/ready").with(as("COOK"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/cashier/orders").with(as("CASHIER"))).andExpect(passesSecurity());
        mvc.perform(get("/api/cashier/orders").with(as("WAITER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/couriers").with(as("CASHIER"))).andExpect(passesSecurity());
        mvc.perform(post("/api/admin/couriers").with(as("CASHIER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/promos").with(as("ADMIN"))).andExpect(passesSecurity());
        mvc.perform(get("/api/me/orders").with(as("COOK"))).andExpect(status().isForbidden());
        // кухня уже есть (AT-05): без своей точки OwnershipGuard ответил бы 403, а проверяем здесь фильтр ролей
        mvc.perform(get("/api/kitchen/orders").with(as("VENUE_MANAGER").jwt(j -> j.claim("venueId", 1L))))
                .andExpect(passesSecurity());
        for (String path : new String[] {"/api/kitchen/orders", "/api/waiter/ready", "/api/cashier/orders",
                "/api/admin/promos"}) {
            mvc.perform(get(path).with(as("CUSTOMER"))).andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/reviews").with(as("CUSTOMER"))).andExpect(passesSecurity());
    }

    @Test
    void guestFlowsAreOpen() throws Exception {
        mvc.perform(get("/api/orders/some-token")).andExpect(passesSecurity());
        mvc.perform(get("/api/board")).andExpect(passesSecurity());
        mvc.perform(get("/api/reviews")).andExpect(passesSecurity());
        mvc.perform(post("/api/reviews")).andExpect(status().isUnauthorized());
    }

    @Test
    void internalNeedsKey() throws Exception {
        mvc.perform(post("/internal/notify")).andExpect(status().isForbidden());
        mvc.perform(post(URI.create("/%69nternal/notify"))).andExpect(status().isForbidden());
        mvc.perform(post("/internal/notify").with(as("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(post("/internal/notify").header("X-Internal-Key", "test-only-internal-key-at-least-32-chars"))
                .andExpect(passesSecurity());
    }

    /** Токен как у core (JwtService): sub, role, typ, exp через {@code ttlSeconds} от сейчас. */
    private static String bearer(String secret, String type, String role, long ttlSeconds) {
        var key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject("1")
                .issuedAt(now.minus(Duration.ofHours(2)))
                .expiresAt(now.plusSeconds(ttlSeconds))
                .claim("role", role)
                .claim("venueId", 1L)
                .claim("typ", type)
                .build();
        String token = new NimbusJwtEncoder(new ImmutableSecret<>(key))
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return "Bearer " + token;
    }

    private static JwtRequestPostProcessor as(String role) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private static ResultMatcher passesSecurity() {
        return result -> assertThat(result.getResponse().getStatus()).isNotIn(401, 403);
    }
}
