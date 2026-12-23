package kg.foodcity.order.order.client;

import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.error.ServiceUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Вызов core {@code POST /internal/quote} (ТЗ §8, architecture.md §4): таймаут 2 с (CoreClientConfig), 1 повтор.
 * core не ответил дважды или ответил 5xx → 503, заказ не создаётся. 400/404 от core — ошибка в данных гостя
 * (например, неизвестный стол) → тот же код гостю.
 */
@Component
public class CoreClient {

    private static final Logger log = LoggerFactory.getLogger(CoreClient.class);

    /** Первая попытка + 1 повтор (ТЗ §8). */
    static final int ATTEMPTS = 2;

    private final RestClient restClient;

    public CoreClient(@Qualifier("coreRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    public InternalQuoteResponse quote(InternalQuoteRequest request) {
        for (int attempt = 1; ; attempt++) {
            try {
                InternalQuoteResponse response = restClient.post()
                        .uri("/internal/quote")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(request)
                        .retrieve()
                        .body(InternalQuoteResponse.class);
                if (response == null) {
                    throw new RestClientException("пустой ответ");
                }
                return response;
            } catch (HttpClientErrorException e) {
                throw clientError(e);
            } catch (RestClientException e) {
                if (attempt >= ATTEMPTS) {
                    log.error("core /internal/quote недоступен после {} попыток", ATTEMPTS, e);
                    throw new ServiceUnavailableException("Меню сейчас недоступно, попробуйте через минуту");
                }
                log.warn("core /internal/quote: попытка {} не удалась ({}), повторяем", attempt, e.getMessage());
            }
        }
    }

    private static RuntimeException clientError(HttpClientErrorException e) {
        if (e.getStatusCode().isSameCodeAs(HttpStatus.BAD_REQUEST)) {
            return new BadRequestException(detail(e, "Корзина не прошла проверку"));
        }
        if (e.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
            return new NotFoundException(detail(e, "Стол или блюдо не найдены"));
        }
        // 401/403 и прочее — наша настройка (например, неверный INTERNAL_KEY), гостю это не исправить
        log.error("core /internal/quote ответил {}: {}", e.getStatusCode(), e.getResponseBodyAsString());
        return new ServiceUnavailableException("Меню сейчас недоступно, попробуйте через минуту");
    }

    /** Текст ошибки core (поле detail его ProblemDetail), иначе запасной текст. */
    private static String detail(HttpClientErrorException e, String fallback) {
        try {
            ProblemDetail problem = e.getResponseBodyAs(ProblemDetail.class);
            return problem != null && problem.getDetail() != null ? problem.getDetail() : fallback;
        } catch (RuntimeException unreadable) {
            return fallback;
        }
    }
}
