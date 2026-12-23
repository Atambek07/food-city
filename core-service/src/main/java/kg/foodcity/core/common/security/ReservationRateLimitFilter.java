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
import kg.foodcity.core.common.error.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Не больше N заявок {@code POST /api/reservations} в минуту с одного IP → 429 (решение по критике дизайна v2,
 * ревью PR #16 M5). Окно фиксированное, счётчики в памяти: core — один экземпляр.
 * <p>
 * IP клиента: снаружи core доступен только через Caddy, а Caddy ставит {@code X-Forwarded-For} сам (чужой заголовок
 * от недоверенного клиента не пропускает). Заголовку верим, только если запрос пришёл с частного/локального адреса
 * (прокси в Docker-сети), и берём в нём самый правый публичный адрес — его подделать нельзя. Иначе — адрес соединения.
 */
@Component
public class ReservationRateLimitFilter extends OncePerRequestFilter {

    private static final Duration WINDOW = Duration.ofMinutes(1);
    /** Порог очистки старых окон: защита памяти от перебора адресов. */
    private static final int MAX_KEYS = 10_000;

    private final int limit;
    private final Clock clock;
    private final HandlerExceptionResolver resolver;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    private record Window(long start, int count) {
    }

    public ReservationRateLimitFilter(@Value("${app.rate-limit.reservations-per-minute:10}") int limit, Clock clock,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.limit = limit;
        this.clock = clock;
        this.resolver = resolver;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !("POST".equals(request.getMethod()) && "/api/reservations".equals(request.getRequestURI()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long now = clock.millis();
        if (windows.size() > MAX_KEYS) {
            windows.values().removeIf(w -> now - w.start() >= WINDOW.toMillis());
        }
        Window w = windows.compute(clientIp(request), (ip, old) ->
                old == null || now - old.start() >= WINDOW.toMillis() ? new Window(now, 1)
                        : new Window(old.start(), old.count() + 1));
        if (w.count() > limit) {
            resolver.resolveException(request, response, null,
                    new TooManyRequestsException("Слишком много заявок с вашего адреса, попробуйте через минуту"));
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
        String[] hops = forwarded.split(",");
        for (int i = hops.length - 1; i >= 0; i--) {
            String hop = hops[i].strip();
            if (!hop.isEmpty() && !isPrivate(hop)) {
                return hop;
            }
        }
        // все адреса частные (локальная сеть, разработка) — ближайший к клиенту
        String first = hops[0].strip();
        return first.isEmpty() ? remote : first;
    }

    private static boolean isPrivate(String ip) {
        try {
            // только литерал IP: getByName с именем хоста пошёл бы в DNS
            if (!ip.matches("\\d{1,3}(\\.\\d{1,3}){3}") && !ip.matches("[0-9a-fA-F:.]*:[0-9a-fA-F:.]*")) {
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
