package kg.foodcity.order.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import kg.foodcity.order.common.error.ForbiddenException;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * {@code /internal/**} — только для второго сервиса: заголовок {@code X-Internal-Key} должен совпасть с
 * {@code INTERNAL_KEY} из env, иначе 403 (architecture.md §4). JWT на этих путях не нужен.
 */
public class InternalKeyFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Internal-Key";
    private static final RequestMatcher INTERNAL = PathPatternRequestMatcher.withDefaults().matcher("/internal/**");

    private final byte[] key;
    private final HandlerExceptionResolver resolver;

    public InternalKeyFilter(String key, HandlerExceptionResolver resolver) {
        if (key == null || key.isBlank()) {
            throw new IllegalStateException("INTERNAL_KEY не задан: без него /internal/** открыт пустым заголовком");
        }
        this.key = key.getBytes(StandardCharsets.UTF_8);
        this.resolver = resolver;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // тот же разбор пути, что у правил доступа (декодированный): /%69nternal/... тоже попадёт под проверку
        return !INTERNAL.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String given = request.getHeader(HEADER);
        // isEqual сравнивает за постоянное время: по времени ответа ключ не подобрать
        if (given != null && MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), key)) {
            chain.doFilter(request, response);
        } else {
            resolver.resolveException(request, response, null,
                    new ForbiddenException("Неверный или отсутствующий " + HEADER));
        }
    }
}
