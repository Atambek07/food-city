package kg.foodcity.order.common.config;

import java.io.IOException;
import java.time.Duration;
import kg.foodcity.order.common.security.InternalKeyFilter;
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
 * HTTP-клиент к core-service для {@code /internal/**} (architecture.md §4): адрес из {@code CORE_URL},
 * заголовок {@code X-Internal-Key} из {@code INTERNAL_KEY}, таймаут 2 с (ТЗ §8). Повтор делает CoreClient.
 */
@Configuration
public class CoreClientConfig {

    static final Duration TIMEOUT = Duration.ofSeconds(2);

    @Bean
    RestClient coreRestClient(RestClient.Builder builder, @Value("${app.core-url}") String coreUrl,
            @Value("${app.internal-key}") String internalKey) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT);
        factory.setReadTimeout(TIMEOUT);
        return configure(builder.requestFactory(factory), coreUrl, internalKey).build();
    }

    /** Адрес и ключ отдельно от таймаутов: тест подменяет транспорт (MockRestServiceServer) и проверяет остальное. */
    public static RestClient.Builder configure(RestClient.Builder builder, String coreUrl, String internalKey) {
        return builder.baseUrl(coreUrl).defaultHeader(InternalKeyFilter.HEADER, internalKey)
                .requestInterceptor(CoreClientConfig::forwardLanguage);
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
}
