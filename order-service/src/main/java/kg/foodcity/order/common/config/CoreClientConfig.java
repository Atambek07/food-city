package kg.foodcity.order.common.config;

import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.time.Duration;
import kg.foodcity.order.common.logging.RequestLogFilter;
import kg.foodcity.order.common.monitoring.ClientTimer;
import kg.foodcity.order.common.security.InternalKeyFilter;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.retry.annotation.EnableRetry;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * HTTP-клиент к core-service для {@code /internal/**} (architecture.md §4): адрес из {@code CORE_URL},
 * заголовок {@code X-Internal-Key} из {@code INTERNAL_KEY}, таймаут 2 с (ТЗ §8). Повтор делает CoreClient.
 */
@Configuration
@EnableRetry
public class CoreClientConfig {

    static final Duration TIMEOUT = Duration.ofSeconds(2);

    @Bean
    RestClient coreRestClient(RestClient.Builder builder, @Value("${app.core-url}") String coreUrl,
            @Value("${app.internal-key}") String internalKey, MeterRegistry meters) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT);
        factory.setReadTimeout(TIMEOUT);
        return configure(builder.requestFactory(factory), coreUrl, internalKey)
                .requestInterceptor(ClientTimer.of(meters, "foodcity.core.requests"))
                .build();
    }

    /** Адрес и ключ отдельно от таймаутов: тест подменяет транспорт (MockRestServiceServer) и проверяет остальное. */
    public static RestClient.Builder configure(RestClient.Builder builder, String coreUrl, String internalKey) {
        return builder.baseUrl(coreUrl).defaultHeader(InternalKeyFilter.HEADER, internalKey)
                .requestInterceptor(CoreClientConfig::forwardLanguage)
                .requestInterceptor(CoreClientConfig::forwardRequestId);
    }

    /**
     * Язык гостя — дальше в core: её ошибку и причины у позиций корзины order пересылает гостю как есть (CoreClient),
     * и они должны прийти уже на кыргызском. Вне HTTP-запроса (планировщик) заголовка нет — core ответит по-русски.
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

    /** Тот же X-Request-Id в core: запрос гостя и вызов core находятся в логах по одному id. */
    static ClientHttpResponse forwardRequestId(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String requestId = MDC.get(RequestLogFilter.MDC_KEY);
        if (requestId != null) {
            request.getHeaders().set(RequestLogFilter.HEADER, requestId);
        }
        return execution.execute(request, body);
    }
}
