package kg.foodcity.order.common.logging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

@ExtendWith(OutputCaptureExtension.class)
class RequestLogFilterTest {

    private final RequestLogFilter filter = new RequestLogFilter();

    @Test
    void keepsClientIdInMdcAndHeaderThenClearsMdc() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/venues");
        request.addHeader(RequestLogFilter.HEADER, "abc-123");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seen = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> seen.set(MDC.get(RequestLogFilter.MDC_KEY)));

        assertThat(seen.get()).isEqualTo("abc-123");
        assertThat(response.getHeader(RequestLogFilter.HEADER)).isEqualTo("abc-123");
        assertThat(MDC.get(RequestLogFilter.MDC_KEY)).isNull();
    }

    @Test
    void unsafeIdIsReplacedWithUuid() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/venues");
        request.addHeader(RequestLogFilter.HEADER, "fake\nline");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> { });

        assertThat(response.getHeader(RequestLogFilter.HEADER))
                .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    @Test
    void logsOneLineWithRoutePatternInsteadOfSecretPath(CapturedOutput output) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/reservations/secret-token-42");
        request.setQueryString("token=also-secret");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/reservations/{token}");
            req.setAttribute(RequestLogFilter.USER_ATTR, "17");
            ((MockHttpServletResponse) res).setStatus(404);
        });

        assertThat(output).contains("GET /api/reservations/{token} 404").contains("пользователь 17")
                .doesNotContain("secret-token-42").doesNotContain("also-secret");
    }

    @Test
    void actuatorIsNotLogged(CapturedOutput output) throws Exception {
        filter.doFilter(new MockHttpServletRequest("GET", "/actuator/health/readiness"),
                new MockHttpServletResponse(), (req, res) -> { });

        assertThat(output).doesNotContain("/actuator/health/readiness");
    }
}
