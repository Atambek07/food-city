package kg.foodcity.order.common.security;

import jakarta.servlet.Filter;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import javax.crypto.spec.SecretKeySpec;
import kg.foodcity.order.common.config.AppProperties;
import kg.foodcity.order.common.logging.RequestLogFilter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

/**
 * Доступ в order-service (ТЗ §4, x-roles в docs/openapi/order.yaml). order только проверяет подпись JWT общим
 * секретом и не хранит пользователей (ADR 0002): роль, точка и зал берутся из токена.
 * <p>
 * Гость без входа: заказ и его статус по секретному токену, оплата, учебный банк, табло, чтение отзывов.
 * 401 и 403 отдаёт общий GlobalExceptionHandler (ProblemDetail).
 */
@EnableMethodSecurity
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder jwtDecoder,
            JwtAuthenticationConverter rolesFromToken,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver,
            AppProperties app) throws Exception {
        String internalKey = app.internalKey();
        AuthenticationEntryPoint unauthorized = (request, response, ex) ->
                resolver.resolveException(request, response, null, ex);
        AccessDeniedHandler forbidden = (request, response, ex) ->
                resolver.resolveException(request, response, null, ex);

        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // ключ X-Internal-Key проверяет InternalKeyFilter ниже
                        .requestMatchers("/internal/**").permitAll()
                        .requestMatchers("/error", "/actuator/health", "/actuator/health/**",
                                "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        // метрики забирает Prometheus по внутренней сети Compose; снаружи путь закрывает Caddy
                        .requestMatchers(GET, "/actuator/prometheus").permitAll()
                        // info, metrics и подробности health — только админ (ЛР 9, задание 5)
                        .requestMatchers("/actuator/**").hasRole("ADMIN")
                        // гость: заказ и статус по секретному токену, оплата, учебный банк (callback проверяет HMAC)
                        .requestMatchers("/api/orders/**", "/api/payments/**", "/bank/**").permitAll()
                        .requestMatchers(GET, "/api/board", "/api/reviews", "/api/config").permitAll()
                        // Web Push: ключ VAPID и подписка браузера на бронь по её секретному токену (AT-14b-webpush)
                        .requestMatchers(GET, "/api/push/public-key").permitAll()
                        .requestMatchers(POST, "/api/reservations/*/push-subscribe").permitAll()
                        // рукопожатие WebSocket открыто: JWT и права на топики проверяет StompAuthInterceptor
                        .requestMatchers("/ws", "/ws/**").permitAll()
                        .requestMatchers("/api/guest/**").permitAll()
                        .requestMatchers(POST, "/api/reviews").hasRole("CUSTOMER")
                        .requestMatchers("/api/me/**").hasRole("CUSTOMER")
                        .requestMatchers("/api/kitchen/**").hasAnyRole("COOK", "VENUE_MANAGER")
                        // отзывы своей точки: список и ответ (ТЗ §6.10, AT-14b-reviews)
                        .requestMatchers("/api/manage/reviews/**", "/api/manage/reviews").hasRole("VENUE_MANAGER")
                        // отчёт своей точки (ТЗ §4, AT-13b)
                        .requestMatchers(GET, "/api/manage/reports/*").hasRole("VENUE_MANAGER")
                        .requestMatchers("/api/waiter/**").hasRole("WAITER")
                        .requestMatchers("/api/visits", "/api/visits/**").hasRole("WAITER")
                        .requestMatchers(POST, "/api/staff/venue-orders/*/rush").hasAnyRole("WAITER", "ADMIN")
                        .requestMatchers("/api/staff/**").hasAnyRole("WAITER", "CASHIER", "COOK", "VENUE_MANAGER")
                        .requestMatchers("/api/cashier/**").hasRole("CASHIER")
                        // список курьеров нужен кассиру для назначения (решение AT-03 №5)
                        .requestMatchers(GET, "/api/admin/couriers").hasAnyRole("ADMIN", "CASHIER")
                        // «Зал» (R6): и админ этажа — зал проверяют сервисы (HallScope)
                        .requestMatchers(GET, "/api/admin/floor").hasAnyRole("ADMIN", "FLOOR_ADMIN")
                        .requestMatchers(POST, "/api/admin/visits/*/waiter", "/api/admin/tasks", "/api/admin/requests/*/done",
                                "/api/admin/requests/*/cancel").hasAnyRole("ADMIN", "FLOOR_ADMIN")
                        // менеджер — только своя точка: проверяет @PreAuthorize в OrderHistoryController
                        .requestMatchers(GET, "/api/admin/orders").hasAnyRole("ADMIN", "VENUE_MANAGER")
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .jwt(jwt -> jwt.decoder(jwtDecoder).jwtAuthenticationConverter(rolesFromToken))
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .addFilterBefore(new InternalKeyFilter(internalKey, resolver), BearerTokenAuthenticationFilter.class)
                .addFilterAfter(rememberUserForLog(), BearerTokenAuthenticationFilter.class)
                // после проверки токена: сотрудникам в зале лимит не нужен. Окну в минуту хватает системных часов — так
                // SecurityConfig не тянет бин Clock в срезы @WebMvcTest
                .addFilterAfter(new OrderRateLimitFilter(app.rateLimit().ordersPerMinute(), Clock.systemUTC(), resolver),
                        BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    /** Id пользователя из токена — для строки лога RequestLogFilter (номер телефона в лог не пишем). */
    private static Filter rememberUserForLog() {
        return (request, response, chain) -> {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
                request.setAttribute(RequestLogFilter.USER_ATTR, auth.getName());
            }
            chain.doFilter(request, response);
        };
    }

    /** HS256 тем же секретом, что в core; принимает только access-токены (claim typ=access). */
    @Bean
    JwtDecoder jwtDecoder(AppProperties app) {
        byte[] bytes = app.jwtSecret().getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET короче 32 байт: задайте длинную случайную строку в .env");
        }
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(bytes, "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<Jwt>(JwtValidators.createDefault(),
                jwt -> "access".equals(jwt.getClaimAsString("typ"))
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Не тот тип токена", null))));
        return decoder;
    }

    /** Claim {@code role} → authority {@code ROLE_<роль>}, чтобы работали hasRole(...). Общий для REST и STOMP. */
    @Bean
    JwtAuthenticationConverter rolesFromToken() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("role");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }
}
