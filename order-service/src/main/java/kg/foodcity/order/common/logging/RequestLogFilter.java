package kg.foodcity.order.common.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Идентификатор каждого запроса: {@code X-Request-Id} клиента (или соседнего сервиса) либо новый UUID. Он лежит в MDC
 * (попадает в каждую строку лога этого запроса), уходит в заголовок ответа и в поле {@code requestId} ProblemDetail
 * (GlobalExceptionHandler), а клиент к core передаёт его дальше (CoreClientConfig) — одна цепочка в логах обоих
 * сервисов.
 * <p>
 * После ответа — одна строка: метод, путь, код, длительность, пользователь. Путь — шаблон контроллера
 * ({@code /api/reservations/{token}}), а не сам адрес: в адресах гостя лежат секретные токены. Query-строку, тело и
 * заголовки (в том числе {@code Authorization}) не пишем. Actuator не пишем: healthcheck и Prometheus дёргают его
 * каждые 10–15 с.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLogFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "requestId";
    /** Id пользователя кладёт SecurityConfig сразу после проверки токена: к концу запроса контекст уже очищен. */
    public static final String USER_ATTR = RequestLogFilter.class.getName() + ".user";

    /** Чужой id берём, только если он короткий и без пробелов и переводов строк: иначе им можно подделать строки лога. */
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private static final Logger log = LoggerFactory.getLogger("kg.foodcity.order.http");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = request.getHeader(HEADER);
        if (id == null || !SAFE_ID.matcher(id).matches()) {
            id = UUID.randomUUID().toString();
        }
        MDC.put(MDC_KEY, id);
        response.setHeader(HEADER, id);
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            if (!request.getRequestURI().startsWith("/actuator")) {
                log.info("{} {} {} {} мс, пользователь {}", request.getMethod(), path(request), response.getStatus(),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), user(request));
            }
            MDC.remove(MDC_KEY);
        }
    }

    /** Шаблон пути знает только Spring MVC; запрос, отбитый раньше (401, 429), пишем как есть. */
    static String path(HttpServletRequest request) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        return pattern != null ? pattern.toString() : request.getRequestURI();
    }

    private static String user(HttpServletRequest request) {
        Object user = request.getAttribute(USER_ATTR);
        return user != null ? user.toString() : "-";
    }
}
