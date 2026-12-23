package kg.foodcity.order;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Настоящий access-токен, как выпускает core, подписанный тестовым секретом из application.properties. */
public final class TestJwt {

    private static final String SECRET = "test-only-jwt-secret-at-least-32-bytes-long";

    private TestJwt() {
    }

    /** Например {@code TestJwt.access("15", "COOK", Map.of("venueId", 2L))}. */
    public static String access(String subject, String role, Map<String, Object> claims) {
        var key = new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        Instant now = Instant.now();
        JwtClaimsSet.Builder builder = JwtClaimsSet.builder().subject(subject).issuedAt(now)
                .expiresAt(now.plusSeconds(900)).claim("role", role).claim("typ", "access");
        claims.forEach(builder::claim);
        return new NimbusJwtEncoder(new ImmutableSecret<>(key))
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), builder.build()))
                .getTokenValue();
    }
}
