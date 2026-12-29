package kg.foodcity.core.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import jakarta.servlet.FilterChain;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import kg.foodcity.core.common.error.TooManyRequestsException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerExceptionResolver;

/** M5: 10 заявок в минуту на IP (здесь 2), X-Forwarded-For только от прокси в частной сети. */
class RateLimitFilterTest {

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-24T10:00:00Z"));
    private final Clock clock = new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };
    private final HandlerExceptionResolver resolver = mock(HandlerExceptionResolver.class);
    private final RateLimitFilter filter = new RateLimitFilter(2, 2, 2, clock, resolver);

    @Test
    void limitsPerIpPerMinute() throws Exception {
        FilterChain chain = mock(FilterChain.class);
        post("203.0.113.5", null, chain);
        post("203.0.113.5", null, chain);
        verify(resolver, never()).resolveException(any(), any(), isNull(), any());
        post("203.0.113.5", null, chain);
        verify(resolver).resolveException(any(), any(), isNull(), any(TooManyRequestsException.class));
        // другой адрес и новое окно — снова можно
        FilterChain other = mock(FilterChain.class);
        post("203.0.113.6", null, other);
        verify(other).doFilter(any(), any());
        now.set(now.get().plusSeconds(61));
        FilterChain later = mock(FilterChain.class);
        post("203.0.113.5", null, later);
        verify(later).doFilter(any(), any());
    }

    @Test
    void loginHasItsOwnCounter() throws Exception {
        // две заявки на бронь не съедают лимит входа с того же адреса
        post("203.0.113.5", null, mock(FilterChain.class));
        post("203.0.113.5", null, mock(FilterChain.class));
        FilterChain chain = mock(FilterChain.class);
        login("203.0.113.5", chain);
        login("203.0.113.5", chain);
        verify(resolver, never()).resolveException(any(), any(), isNull(), any());
        login("203.0.113.5", chain);
        verify(resolver).resolveException(any(), any(), isNull(), any(TooManyRequestsException.class));
    }

    private void login(String ip, FilterChain chain) throws Exception {
        MockHttpServletRequest r = new MockHttpServletRequest("POST", "/api/auth/login");
        r.setRemoteAddr(ip);
        filter.doFilter(r, new MockHttpServletResponse(), chain);
    }

    @Test
    void forwardedForTrustedOnlyFromPrivateProxy() {
        // Caddy в Docker-сети: правый публичный адрес — клиент; левый (подделка клиента) не берём
        assertThat(RateLimitFilter.clientIp(request("172.18.0.5", "1.2.3.4, 203.0.113.5")))
                .isEqualTo("203.0.113.5");
        // прямой запрос из интернета: заголовок клиента игнорируем
        assertThat(RateLimitFilter.clientIp(request("198.51.100.7", "1.2.3.4"))).isEqualTo("198.51.100.7");
        // L7: хопы-не-IP пропускаются
        assertThat(RateLimitFilter.clientIp(request("172.18.0.5", "203.0.113.5, unknown, garbage")))
                .isEqualTo("203.0.113.5");
        assertThat(RateLimitFilter.clientIp(request("172.18.0.5", "unknown"))).isEqualTo("172.18.0.5");
        // локальная разработка без заголовка
        assertThat(RateLimitFilter.clientIp(request("127.0.0.1", null))).isEqualTo("127.0.0.1");
    }

    @Test
    void otherPathsAreNotLimited() {
        MockHttpServletRequest get = request("203.0.113.5", null);
        get.setMethod("GET");
        assertThat(filter.shouldNotFilter(get)).isTrue();
    }

    private void post(String ip, String forwarded, FilterChain chain) throws Exception {
        filter.doFilter(request(ip, forwarded), new MockHttpServletResponse(), chain);
    }

    private static MockHttpServletRequest request(String ip, String forwarded) {
        MockHttpServletRequest r = new MockHttpServletRequest("POST", "/api/reservations");
        r.setRemoteAddr(ip);
        if (forwarded != null) {
            r.addHeader("X-Forwarded-For", forwarded);
        }
        return r;
    }
}
