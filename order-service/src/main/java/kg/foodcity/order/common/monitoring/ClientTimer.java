package kg.foodcity.order.common.monitoring;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * Timer времени вызова соседнего сервиса (ЛР 9, задание 6): теги {@code method} и {@code outcome} — SUCCESS,
 * CLIENT_ERROR (4xx), SERVER_ERROR (5xx) или IO_ERROR (тайм-аут, сервис недоступен). Путь в тег не идёт: в нём id и
 * токены, тегов стало бы без счёта.
 */
public final class ClientTimer {

    private ClientTimer() {
    }

    public static ClientHttpRequestInterceptor of(MeterRegistry registry, String name) {
        return (request, body, execution) -> {
            Timer.Sample sample = Timer.start(registry);
            String outcome = "IO_ERROR";
            try {
                ClientHttpResponse response = execution.execute(request, body);
                outcome = outcome(response.getStatusCode());
                return response;
            } finally {
                sample.stop(Timer.builder(name).description("Вызовы соседнего сервиса")
                        .tag("method", request.getMethod().name()).tag("outcome", outcome)
                        .register(registry));
            }
        };
    }

    static String outcome(HttpStatusCode status) {
        if (status.is5xxServerError()) {
            return "SERVER_ERROR";
        }
        return status.is4xxClientError() ? "CLIENT_ERROR" : "SUCCESS";
    }
}
