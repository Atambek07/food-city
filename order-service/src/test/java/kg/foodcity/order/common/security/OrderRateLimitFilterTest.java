package kg.foodcity.order.common.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import jakarta.servlet.FilterChain;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import kg.foodcity.order.common.error.TooManyRequestsException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerExceptionResolver;

/** Аудит 2027-01-01: анонимные заказы с одного IP — не больше N в минуту (здесь 2); сотрудники в зале — без лимита. */
class OrderRateLimitFilterTest {

    private final Clock clock = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);
    private final HandlerExceptionResolver resolver = mock(HandlerExceptionResolver.class);
    private final OrderRateLimitFilter filter = new OrderRateLimitFilter(2, clock, resolver);

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void limitsAnonymousOrdersPerIp() throws Exception {
        FilterChain chain = mock(FilterChain.class);
        post("/api/orders", "203.0.113.5", chain);
        post("/api/orders", "203.0.113.5", chain);
        verify(resolver, never()).resolveException(any(), any(), isNull(), any());
        post("/api/orders", "203.0.113.5", chain);
        verify(resolver).resolveException(any(), any(), isNull(), any(TooManyRequestsException.class));
        FilterChain other = mock(FilterChain.class);
        post("/api/orders", "203.0.113.6", other);
        verify(other).doFilter(any(), any());
    }

    @Test
    void staffIsNotLimited() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("7", null,
                List.of(new SimpleGrantedAuthority("ROLE_WAITER"))));
        FilterChain chain = mock(FilterChain.class);
        for (int i = 0; i < 5; i++) {
            post("/api/orders", "203.0.113.5", chain);
        }
        verify(resolver, never()).resolveException(any(), any(), isNull(), any());
    }

    @Test
    void otherPathsAreNotLimited() throws Exception {
        FilterChain chain = mock(FilterChain.class);
        for (int i = 0; i < 5; i++) {
            post("/api/orders/quote", "203.0.113.5", chain);
        }
        verify(resolver, never()).resolveException(any(), any(), isNull(), any());
    }

    @Test
    void trustsForwardedForOnlyFromPrivateProxy() throws Exception {
        // прокси в Docker-сети передаёт настоящий адрес: у каждого гостя свой счётчик
        FilterChain chain = mock(FilterChain.class);
        for (int i = 1; i <= 3; i++) {
            MockHttpServletRequest r = new MockHttpServletRequest("POST", "/api/orders");
            r.setRemoteAddr("172.18.0.5");
            r.addHeader("X-Forwarded-For", "203.0.113." + i);
            filter.doFilter(r, new MockHttpServletResponse(), chain);
        }
        verify(resolver, never()).resolveException(any(), any(), isNull(), any());
    }

    private void post(String path, String ip, FilterChain chain) throws Exception {
        MockHttpServletRequest r = new MockHttpServletRequest("POST", path);
        r.setRemoteAddr(ip);
        filter.doFilter(r, new MockHttpServletResponse(), chain);
    }
}
