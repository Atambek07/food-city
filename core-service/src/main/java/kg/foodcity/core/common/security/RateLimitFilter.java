package kg.foodcity.core.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import kg.foodcity.core.common.config.AppProperties;
import kg.foodcity.core.common.error.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Лимит запросов в минуту с одного IP → 429: заявки на бронь (решение по критике дизайна v2, ревью PR #16 M5),
 * вход (перебор паролей и нагрузка BCrypt на CPU) и регистрация (спам аккаунтов). Окно фиксированное, у каждого
 * адреса своё; счётчики в памяти: core — один экземпляр.
 * <p>
 * IP клиента: снаружи core доступен только через Caddy, а Caddy ставит {@code X-Forwarded-For} сам (чужой заголовок
 * от недоверенного клиента не пропускает). Заголовку верим, только если запрос пришёл с частного/локального адреса
 * (прокси в Docker-сети), и берём в нём самый правый публичный адрес — его подделать нельзя. Иначе — адрес соединения.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Duration WINDOW = Duration.ofMinutes(1);
    /** Порог очистки старых окон: защита памяти от перебора адресов. */
    private static final int MAX_KEYS = 10_000;

    private final Map<String, Rule> rules;
    private final Clock clock;
    private final HandlerExceptionResolver resolver;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    private record Window(long start, int count) {
    }

    private record Rule(int perMinute, String message) {
    }

    @Autowired
    public RateLimitFilter(AppProperties app, Clock clock,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this(app.rateLimit().reservationsPerMinute(), app.rateLimit().loginsPerMinute(),
                app.rateLimit().registrationsPerMinute(), clock, resolver);
    }

    RateLimitFilter(int reservations, int logins, int registrations, Clock clock, HandlerExceptionResolver resolver) {
        this.rules = Map.of(
                "/api/reservations", new Rule(reservations, "Слишком много заявок с вашего адреса, попробуйте через минуту"),
                "/api/auth/login", new Rule(logins, "Слишком много попыток входа, попробуйте через минуту"),
                "/api/auth/register", new Rule(registrations, "Слишком много регистраций с вашего адреса, попробуйте через минуту"));
        this.clock = clock;
        this.resolver = resolver;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !("POST".equals(request.getMethod()) && rules.containsKey(request.getRequestURI()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long now = clock.millis();
        if (windows.size() > MAX_KEYS) {
            windows.values().removeIf(w -> now - w.start() >= WINDOW.toMillis());
        }
        Rule rule = rules.get(request.getRequestURI());
        Window w = windows.compute(request.getRequestURI() + "|" + clientIp(request), (key, old) ->
                old == null || now - old.start() >= WINDOW.toMillis() ? new Window(now, 1)
                        : new Window(old.start(), old.count() + 1));
        if (w.count() > rule.perMinute()) {
            resolver.resolveException(request, response, null, new TooManyRequestsException(rule.message()));
            return;
        }
        chain.doFilter(request, response);
    }

    static String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || !isPrivate(remote)) {
            return remote;
        }
        // хопы, которые не IP-литерал (мусор, «unknown», имя хоста), пропускаем (L7)
        java.util.List<String> hops = java.util.Arrays.stream(forwarded.split(","))
                .map(String::strip).filter(RateLimitFilter::isIpLiteral).toList();
        for (int i = hops.size() - 1; i >= 0; i--) {
            if (!isPrivate(hops.get(i))) {
                return hops.get(i);
            }
        }
        // все адреса частные (локальная сеть, разработка) — ближайший к клиенту
        return hops.isEmpty() ? remote : hops.getFirst();
    }

    /** Только литерал IP: getByName с именем хоста пошёл бы в DNS. */
    private static boolean isIpLiteral(String ip) {
        return ip.matches("\\d{1,3}(\\.\\d{1,3}){3}") || ip.matches("[0-9a-fA-F:.]*:[0-9a-fA-F:.]*");
    }

    private static boolean isPrivate(String ip) {
        try {
            if (!isIpLiteral(ip)) {
                return false;
            }
            InetAddress a = InetAddress.getByName(ip);
            return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress()
                    || (a.getAddress().length == 16 && (a.getAddress()[0] & 0xfe) == 0xfc);
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
