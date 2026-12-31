package kg.foodcity.order.order.client;

import kg.foodcity.order.common.error.ApiException;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.error.ServiceUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Recover;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Вызов core {@code POST /internal/quote} (ТЗ §8, architecture.md §4): таймаут 2 с (CoreClientConfig), повторы —
 * {@code @Retryable} (ЛР 7, доп. задание): до 3 попыток с паузой 200, затем 400 мс, только при 5xx, тайм-ауте и
 * недоступности; ответ 4xx не повторяем — повтор дал бы то же. Попытки кончились → 503, заказ не создаётся. 400/404 от core — ошибка в данных гостя
 * (например, неизвестный стол) → тот же код гостю.
 */
@Component
public class CoreClient {

    private static final Logger log = LoggerFactory.getLogger(CoreClient.class);

    /** Первая попытка + 2 повтора с растущей паузой (decisions 01.01.2027: было 1 повтор по ТЗ §8). */
    static final int ATTEMPTS = 3;

    private final RestClient restClient;

    public CoreClient(@Qualifier("coreRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    /**
     * quote только считает цены и ничего не меняет в core — повторять POST безопасно. Ошибки гостя (ApiException из
     * 4xx) не повторяются и уходят как есть ({@code notRecoverable}).
     */
    @Retryable(retryFor = RestClientException.class, noRetryFor = HttpClientErrorException.class,
            notRecoverable = ApiException.class, maxAttempts = ATTEMPTS,
            backoff = @Backoff(delay = 200, multiplier = 2))
    public InternalQuoteResponse quote(InternalQuoteRequest request) {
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
            log.warn("core /internal/quote: попытка не удалась ({})", e.getMessage());
            throw e;
        }
    }

    @Recover
    public InternalQuoteResponse quoteUnavailable(RestClientException e, InternalQuoteRequest request) {
        log.error("core /internal/quote недоступен после {} попыток", ATTEMPTS, e);
        throw new ServiceUnavailableException("Меню сейчас недоступно, попробуйте через минуту");
    }

    /** Стол по QR-токену (публичный {@code GET /api/tables/{qrToken}} в core): нет/выключен → 404, core недоступен → 503. */
    public record TablePublic(Long id, String number, int capacity, HallRef hall) {
    }

    public record HallRef(Long id) {
    }

    @Retryable(retryFor = RestClientException.class, noRetryFor = HttpClientErrorException.class,
            notRecoverable = ApiException.class, maxAttempts = ATTEMPTS,
            backoff = @Backoff(delay = 200, multiplier = 2))
    public TablePublic table(String qrToken) {
        try {
            TablePublic table = restClient.get().uri("/api/tables/{token}", qrToken).retrieve().body(TablePublic.class);
            if (table == null || table.hall() == null) {
                throw new RestClientException("пустой ответ");
            }
            return table;
        } catch (HttpClientErrorException.NotFound e) {
            throw new kg.foodcity.order.common.error.NotFoundException("Стол не найден");
        }
    }

    @Recover
    public TablePublic tableUnavailable(RestClientException e, String qrToken) {
        log.error("core /api/tables недоступен", e);
        throw new ServiceUnavailableException("Сервис столов недоступен, попробуйте через минуту");
    }

    public record VenueRatingRequest(java.math.BigDecimal ratingAvg, int ratingCount) {
    }

    /**
     * Рейтинг точки после отзыва или скрытия (ТЗ §6.10, core {@code PUT /internal/venues/{id}/rating}). Без повтора:
     * ошибка — исключение, вызывающий пишет в лог; следующий отзыв пришлёт актуальное значение.
     */
    public void setVenueRating(long venueId, java.math.BigDecimal ratingAvg, int ratingCount) {
        restClient.put()
                .uri("/internal/venues/{id}/rating", venueId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new VenueRatingRequest(ratingAvg, ratingCount))
                .retrieve()
                .toBodilessEntity();
    }

    /** Ответ core на deposit-paid: учтён (204, и повтор), отказ (409 — бронь отменена или платёж чужой), повторить позже. */
    public enum DepositPaidResult { ACCEPTED, REJECTED, RETRY }

    public record DepositPaidRequest(Long paymentId) {
    }

    /** Только эти 409 core означают «депозит не нужен» → возврат гостю; любой другой 409 — ошибка с повтором. */
    static final java.util.Set<String> DEPOSIT_REJECTED_TYPES =
            java.util.Set.of("/problems/reservation-cancelled", "/problems/payment-mismatch");

    /** Путь поля {@code type} ProblemDetail ({@code /problems/<код>}, относительный или абсолютный URI). */
    private static String type(HttpClientErrorException e) {
        try {
            ProblemDetail problem = e.getResponseBodyAs(ProblemDetail.class);
            return problem != null && problem.getType() != null ? problem.getType().getPath() : null;
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    /**
     * order → core {@code POST /internal/reservations/{id}/deposit-paid} (architecture.md §4 вызов 6, AT-10b).
     * Одна попытка без исключений наружу: повторяет планировщик (DepositNotifier), в лог — одна строка без стека.
     * 409 с {@code type} {@link #DEPOSIT_REJECTED_TYPES} → REJECTED (возврат); прочий 409 → RETRY.
     */
    public DepositPaidResult depositPaid(Long reservationId, Long paymentId) {
        try {
            restClient.post()
                    .uri("/internal/reservations/{id}/deposit-paid", reservationId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new DepositPaidRequest(paymentId))
                    .retrieve()
                    .toBodilessEntity();
            return DepositPaidResult.ACCEPTED;
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().isSameCodeAs(HttpStatus.CONFLICT) && DEPOSIT_REJECTED_TYPES.contains(type(e))) {
                log.warn("core отклонил депозит {} брони {}: {}", paymentId, reservationId, detail(e, "409"));
                return DepositPaidResult.REJECTED;
            }
            // прочий 409, 403/404/400 — настройка или данные; повтор планировщиком, чтобы деньги не потерялись молча
            log.error("core deposit-paid брони {} ответил {}: {}", reservationId, e.getStatusCode(),
                    e.getResponseBodyAsString());
            return DepositPaidResult.RETRY;
        } catch (RestClientException e) {
            log.warn("core deposit-paid брони {} недоступен ({}), повторим позже", reservationId, e.getMessage());
            return DepositPaidResult.RETRY;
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
