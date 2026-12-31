package kg.foodcity.core.common.monitoring;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Состояние order-service в /actuator/health (компонент {@code orderService}, ЛР 9, задание 5): UP/DOWN и время ответа его
 * liveness. В readiness не входит: если order-service лежит, этот сервис всё равно принимает запросы (часть функций
 * отвечает ошибкой), и перезапускать или убирать его из балансировки незачем.
 */
@Component
public class OrderServiceHealthIndicator implements HealthIndicator {

    private static final Duration TIMEOUT = Duration.ofSeconds(1);

    private final RestClient client;

    public OrderServiceHealthIndicator(RestClient.Builder builder, @Value("${app.order-url}") String url) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT);
        factory.setReadTimeout(TIMEOUT);
        this.client = builder.clone().baseUrl(url).requestFactory(factory).build();
    }

    @Override
    public Health health() {
        long start = System.nanoTime();
        try {
            client.get().uri("/actuator/health/liveness").retrieve().toBodilessEntity();
            return Health.up().withDetail("responseTimeMs", millisSince(start)).build();
        } catch (RestClientException e) {
            return Health.down().withDetail("responseTimeMs", millisSince(start))
                    .withDetail("error", e.getClass().getSimpleName()).build();
        }
    }

    private static long millisSince(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }
}
