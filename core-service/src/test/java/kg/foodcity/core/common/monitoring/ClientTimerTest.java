package kg.foodcity.core.common.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

class ClientTimerTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final ClientHttpRequestInterceptor timer = ClientTimer.of(registry, "foodcity.order.requests");

    @Test
    void recordsOutcomeByStatus() throws Exception {
        MockClientHttpRequest request = new MockClientHttpRequest(HttpMethod.POST, URI.create("http://order/internal/x"));

        timer.intercept(request, new byte[0], (req, body) -> new MockClientHttpResponse(new byte[0], HttpStatus.OK));
        timer.intercept(request, new byte[0],
                (req, body) -> new MockClientHttpResponse(new byte[0], HttpStatus.SERVICE_UNAVAILABLE));

        assertThat(registry.get("foodcity.order.requests").tag("method", "POST").tag("outcome", "SUCCESS").timer()
                .count()).isEqualTo(1);
        assertThat(registry.get("foodcity.order.requests").tag("outcome", "SERVER_ERROR").timer().count())
                .isEqualTo(1);
    }

    @Test
    void timeoutIsIoError() {
        MockClientHttpRequest request = new MockClientHttpRequest(HttpMethod.GET, URI.create("http://order/internal/x"));

        assertThatThrownBy(() -> timer.intercept(request, new byte[0], (req, body) -> {
            throw new IOException("timeout");
        })).isInstanceOf(IOException.class);

        assertThat(registry.get("foodcity.order.requests").tag("outcome", "IO_ERROR").timer().count()).isEqualTo(1);
        assertThat(ClientTimer.outcome(HttpStatus.NOT_FOUND)).isEqualTo("CLIENT_ERROR");
    }
}
