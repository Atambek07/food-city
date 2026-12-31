package kg.foodcity.core.common.config;

import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.time.Duration;
import kg.foodcity.core.common.logging.RequestLogFilter;
import kg.foodcity.core.common.monitoring.ClientTimer;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * HTTP-клиент к order-service для {@code /internal/**} (architecture.md §4, вызовы 3–5, 7): адрес из
 * {@code ORDER_URL}, заголовок {@code X-Internal-Key}, таймаут 2 с (ТЗ §8). Повторы решает OrderClient.
 */
@Configuration
public class OrderClientConfig {

    static final Duration TIMEOUT = Duration.ofSeconds(2);

    /** Имя заголовка — как у InternalKeyFilter обоих сервисов. */
    public static final String INTERNAL_KEY_HEADER = "X-Internal-Key";

    @Bean
    RestClient orderRestClient(RestClient.Builder builder, @Value("${app.order-url}") String orderUrl,
            @Value("${app.internal-key}") String internalKey, MeterRegistry meters) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT);
        factory.setReadTimeout(TIMEOUT);
        return configure(builder.requestFactory(factory), orderUrl, internalKey)
                .requestInterceptor(ClientTimer.of(meters, "foodcity.order.requests"))
                .build();
    }

    /** Адрес и ключ отдельно от таймаутов: тест подменяет транспорт (MockRestServiceServer) и проверяет остальное. */
    public static RestClient.Builder configure(RestClient.Builder builder, String orderUrl, String internalKey) {
        return builder.baseUrl(orderUrl).defaultHeader(INTERNAL_KEY_HEADER, internalKey)
                .requestInterceptor(OrderClientConfig::forwardLanguage)
                .requestInterceptor(OrderClientConfig::forwardRequestId);
    }

    /**
     * Язык гостя — дальше в order: его ошибку core пересылает гостю как есть (OrderClient), и она должна прийти
     * уже на кыргызском. Вне HTTP-запроса (планировщик) заголовка нет — order ответит по-русски.
     */
    static ClientHttpResponse forwardLanguage(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            String lang = attrs.getRequest().getHeader(HttpHeaders.ACCEPT_LANGUAGE);
            if (lang != null) {
                request.getHeaders().set(HttpHeaders.ACCEPT_LANGUAGE, lang);
            }
        }
        return execution.execute(request, body);
    }

    /** Тот же X-Request-Id в order: запрос гостя и вызов order находятся в логах по одному id. */
    static ClientHttpResponse forwardRequestId(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String requestId = MDC.get(RequestLogFilter.MDC_KEY);
        if (requestId != null) {
            request.getHeaders().set(RequestLogFilter.HEADER, requestId);
        }
        return execution.execute(request, body);
    }
}
