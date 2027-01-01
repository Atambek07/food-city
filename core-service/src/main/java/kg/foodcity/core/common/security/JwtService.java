package kg.foodcity.core.common.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import kg.foodcity.core.auth.AppUser;
import kg.foodcity.core.auth.Role;
import kg.foodcity.core.common.config.AppProperties;
import kg.foodcity.core.common.error.UnauthorizedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

/**
 * Выпуск и разбор JWT (ADR 0002): HS256, общий секрет {@code JWT_SECRET}.
 * <p>
 * Access: {@code sub} = id пользователя, {@code role}, {@code venueId} (повар, менеджер), {@code hallId} (официант),
 * {@code typ=access}. Refresh: только {@code sub} и {@code typ=refresh}. Поле {@code typ} не даёт выдать refresh за access.
 */
@Service
public class JwtService {

    static final String TYPE = "typ";
    static final String ACCESS = "access";
    static final String REFRESH = "refresh";
    static final String VERSION = "ver";

    public record RefreshClaims(Long userId, int tokenVersion) {
    }

    private final JwtEncoder encoder;
    private final JwtDecoder refreshDecoder;
    private final Clock clock;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    @Autowired
    public JwtService(AppProperties app, Clock clock) {
        this(app.jwtSecret(), app.accessTtl(), app.refreshTtl(), clock);
    }

    /** Значения напрямую — для тестов (свой TTL, чужой секрет). */
    public JwtService(String secret, Duration accessTtl, Duration refreshTtl, Clock clock) {
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key(secret)));
        this.refreshDecoder = decoder(secret, REFRESH);
        this.clock = clock;
        this.accessTtl = accessTtl;
        this.refreshTtl = refreshTtl;
    }

    public String access(AppUser user) {
        JwtClaimsSet.Builder claims = claims(user, ACCESS, accessTtl).claim("role", user.getRole().name());
        if (user.getVenueId() != null) {
            claims.claim("venueId", user.getVenueId());
        }
        if (user.getHallId() != null) {
            claims.claim("hallId", user.getHallId());
        }
        // имя сотрудника для экранов order-service (касса видит, чью выручку принимает)
        if (user.getName() != null && user.getRole() != Role.CUSTOMER) {
            claims.claim("name", user.getName());
        }
        return encode(claims);
    }

    public String refresh(AppUser user) {
        return encode(claims(user, REFRESH, refreshTtl).claim(VERSION, user.getTokenVersion()));
    }

    /** id пользователя и версия сессий из refresh-токена; подпись, срок и тип проверяются здесь. */
    public RefreshClaims parseRefresh(String token) {
        try {
            Jwt jwt = refreshDecoder.decode(token);
            Number version = jwt.getClaim(VERSION);
            // токены до V67 без версии — версия 0
            return new RefreshClaims(Long.valueOf(jwt.getSubject()), version == null ? 0 : version.intValue());
        } catch (JwtException | NumberFormatException | ClassCastException e) {
            throw new UnauthorizedException("Refresh-токен неверен или истёк, войдите заново");
        }
    }

    public Duration accessTtl() {
        return accessTtl;
    }

    /** Проверка подписи HS256, срока и типа токена. Тем же кодом пользуется SecurityConfig (и копия в order). */
    static JwtDecoder decoder(String secret, String type) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key(secret)).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<Jwt>(JwtValidators.createDefault(),
                jwt -> type.equals(jwt.getClaimAsString(TYPE))
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Не тот тип токена", null))));
        return decoder;
    }

    static SecretKey key(String secret) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        // HS256 требует ключ не короче 256 бит; короткий секрет (например change-me) — ошибка запуска, а не слабая подпись
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET короче 32 байт: задайте длинную случайную строку в .env");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    private JwtClaimsSet.Builder claims(AppUser user, String type, Duration ttl) {
        Instant now = clock.instant();
        return JwtClaimsSet.builder()
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .claim(TYPE, type);
    }

    private String encode(JwtClaimsSet.Builder claims) {
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }
}
