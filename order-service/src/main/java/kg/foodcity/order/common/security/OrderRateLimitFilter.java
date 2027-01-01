package kg.foodcity.order.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import kg.foodcity.order.common.error.TooManyRequestsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Лимит анонимных заказов с одного IP → 429 (аудит 2027-01-01). Заказ доставки «наличными курьеру» без входа сразу
 * уходит на кухню, а лимит «1 неоплаченный на телефон» обходится любым новым номером — без этого фильтра скрипт
 * засыпал бы кухни фальшивыми заказами. Официант, кассир и админ оформляют заказы в зале с общего Wi-Fi — для них
 * лимита нет, поэтому фильтр стоит после проверки токена. Окно фиксированное, счётчики в памяти: order — один экземпляр.
 * <p>
 * IP клиента — по тем же правилам, что RateLimitFilter в core (копия: общего модуля у сервисов нет):
 * {@code X-Forwarded-For} верим только от прокси в частной сети и берём самый правый публичный адрес.
 */
public class OrderRateLimitFilter extends OncePerRequestFilter {

    static final String MESSAGE = "Слишком много заказов с вашего адреса, попробуйте через минуту";

    private static final Duration WINDOW = Duration.ofMinutes(1);
    /** Порог очистки старых окон: защита памяти от перебора адресов. */
    private static final int MAX_KEYS = 10_000;
    private static final Set<String> STAFF = Set.of("ROLE_WAITER", "ROLE_CASHIER", "ROLE_ADMIN");

    private final int perMinute;
    private final Clock clock;
    private final HandlerExceptionResolver resolver;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    private record Window(long start, int count) {
    }

    public OrderRateLimitFilter(int perMinute, Clock clock, HandlerExceptionResolver resolver) {
        this.perMinute = perMinute;
        this.clock = clock;
        this.resolver = resolver;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !("POST".equals(request.getMethod()) && "/api/orders".equals(request.getRequestURI())) || isStaff();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long now = clock.millis();
        if (windows.size() > MAX_KEYS) {
            windows.values().removeIf(w -> now - w.start() >= WINDOW.toMillis());
        }
        Window w = windows.compute(clientIp(request), (key, old) ->
                old == null || now - old.start() >= WINDOW.toMillis() ? new Window(now, 1)
                        : new Window(old.start(), old.count() + 1));
        if (w.count() > perMinute) {
            resolver.resolveException(request, response, null, new TooManyRequestsException(MESSAGE));
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean isStaff() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(STAFF::contains);
    }

    static String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || !isPrivate(remote)) {
            return remote;
        }
        List<String> hops = Arrays.stream(forwarded.split(",")).map(String::strip)
                .filter(OrderRateLimitFilter::isIpLiteral).toList();
        for (int i = hops.size() - 1; i >= 0; i--) {
            if (!isPrivate(hops.get(i))) {
                return hops.get(i);
            }
        }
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
