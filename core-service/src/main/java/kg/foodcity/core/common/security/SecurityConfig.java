package kg.foodcity.core.common.security;

import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;

import jakarta.servlet.Filter;
import kg.foodcity.core.common.logging.RequestLogFilter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Кто куда может (ТЗ §4, x-roles в docs/openapi/core.yaml). Правила — по префиксу пути: /api/manage — менеджер точки,
 * /api/cashier — кассир, /api/admin — админ. Владение точкой проверяет {@link OwnershipGuard} в сервисах.
 * <p>
 * Сессий нет (STATELESS): каждый запрос несёт JWT в {@code Authorization: Bearer}. CSRF выключен — cookie не используем.
 * 401 и 403 отдаёт общий GlobalExceptionHandler: тот же ProblemDetail, что у остальных ошибок.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder jwtDecoder,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver,
            @Value("${app.internal-key}") String internalKey) throws Exception {
        AuthenticationEntryPoint unauthorized = (request, response, ex) ->
                resolver.resolveException(request, response, null, ex);
        AccessDeniedHandler forbidden = (request, response, ex) ->
                resolver.resolveException(request, response, null, ex);

        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // ключ X-Internal-Key проверяет InternalKeyFilter ниже
                        .requestMatchers("/internal/**").permitAll()
                        .requestMatchers("/api/auth/**", "/error", "/actuator/health", "/actuator/health/**",
                                "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        // метрики забирает Prometheus по внутренней сети Compose; снаружи путь закрывает Caddy
                        .requestMatchers(GET, "/actuator/prometheus").permitAll()
                        // info, metrics и подробности health — только админ (ЛР 9, задание 5)
                        .requestMatchers("/actuator/**").hasRole("ADMIN")
                        // гость: меню, стол по QR, баннеры, поиск, свободные места
                        .requestMatchers(GET, "/api/venues", "/api/venues/*/menu", "/api/search", "/api/tables/*",
                                "/api/banners", "/api/booking/**").permitAll()
                        // фото блюд — статика из volume (BK-04), открываются по image_url без входа
                        .requestMatchers(GET, "/files/**").permitAll()
                        // бронь: гость по секретной ссылке; клиент с токеном привязывает бронь к аккаунту
                        .requestMatchers("/api/reservations/**").permitAll()
                        .requestMatchers("/api/me").authenticated()
                        .requestMatchers("/api/me/**").hasRole("CUSTOMER")
                        .requestMatchers(PATCH, "/api/manage/dishes/*/availability").hasAnyRole("COOK", "VENUE_MANAGER")
                        .requestMatchers(PATCH, "/api/manage/modifier-options/*/availability").hasAnyRole("COOK", "VENUE_MANAGER")
                        .requestMatchers("/api/manage/**").hasRole("VENUE_MANAGER")
                        // брони у кассы ведёт и админ (AT-10)
                        // админ этажа: «Зал» читает план этажа и брони на ближайшие часы, менять ничего не может
                        .requestMatchers(GET, "/api/cashier/reservations").hasAnyRole("CASHIER", "ADMIN", "FLOOR_ADMIN")
                        .requestMatchers(GET, "/api/admin/halls", "/api/admin/tables").hasAnyRole("ADMIN", "FLOOR_ADMIN")
                        .requestMatchers("/api/cashier/reservations/**").hasAnyRole("CASHIER", "ADMIN")
                        .requestMatchers("/api/cashier/**").hasRole("CASHIER")
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/waiter/**").hasRole("WAITER")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .jwt(jwt -> jwt.decoder(jwtDecoder).jwtAuthenticationConverter(rolesFromToken()))
                        .bearerTokenResolver(ignoreTokenOnAuthPaths())
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .addFilterBefore(new InternalKeyFilter(internalKey, resolver), BearerTokenAuthenticationFilter.class)
                .addFilterAfter(rememberUserForLog(), BearerTokenAuthenticationFilter.class);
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

    /** Принимает только access-токены; refresh в заголовке Authorization → 401. */
    @Bean
    JwtDecoder jwtDecoder(@Value("${app.jwt-secret}") String secret) {
        return JwtService.decoder(secret, JwtService.ACCESS);
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * На /api/auth/** заголовок Authorization не смотрим: фронт может прислать просроченный access вместе с
     * запросом refresh или входа, и это не должно давать 401.
     */
    private static BearerTokenResolver ignoreTokenOnAuthPaths() {
        DefaultBearerTokenResolver resolver = new DefaultBearerTokenResolver();
        RequestMatcher authPaths = PathPatternRequestMatcher.withDefaults().matcher("/api/auth/**");
        return request -> authPaths.matches(request) ? null : resolver.resolve(request);
    }

    /** Claim {@code role} → authority {@code ROLE_<роль>}, чтобы работали hasRole(...). */
    private static JwtAuthenticationConverter rolesFromToken() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("role");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }
}
