package kg.foodcity.core.booking.client;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.core.booking.dto.CartItem;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.ServiceUnavailableException;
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
 * Вызовы order-service для брони (architecture.md §4): депозит (№5), возврат (№7), предзаказ (№3), уведомление
 * (№4). Таймаут 2 с — OrderClientConfig. Контракты — order.yaml ({@code DepositPaymentRequest}, {@code Payment},
 * {@code PreorderRequest}, {@code PreorderCreated}, {@code NotifyRequest}).
 * <p>
 * Депозит и возврат идемпотентны на стороне order (повтор по той же брони/платежу — тот же ответ), поэтому
 * 1 повтор (ТЗ §8). Предзаказ без Idempotency-Key: повтор после таймаута мог бы создать второй заказ — не повторяем.
 * Уведомление — «выстрелил и забыл»: сбой только в лог, бронь от него не ломается.
 */
@Component
public class OrderClient {

    private static final Logger log = LoggerFactory.getLogger(OrderClient.class);

    static final int ATTEMPTS = 2;
    private static final String UNAVAILABLE = "Оплата и предзаказ сейчас недоступны, попробуйте через минуту";

    private final RestClient restClient;

    public OrderClient(@Qualifier("orderRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    public record DepositRequest(Long reservationId, @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount) {
    }

    /** Нужные core поля схемы {@code Payment}; остальные пропускаем при любой настройке ObjectMapper. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payment(Long id, String status) {
    }

    public record PreorderRequest(Long reservationId, @JsonFormat(shape = JsonFormat.Shape.STRING)
            OffsetDateTime scheduledAt, Long customerId, String customerName, String phone, String lang,
            String paymentMethod, String tableNumber, List<CartItem> items) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PreorderCreated(Long orderId, String publicToken, Long paymentId) {
    }

    /** {@code event}: CONFIRMED, REMINDER, STATUS_CHANGED (NotifyRequest). */
    public record NotifyRequest(String reservationToken, Long customerId, String event, String reservationStatus,
            String lang) {
    }

    public record CancelRequest(String reason) {
    }

    /** Платёж депозита в учебном банке → id платежа (страница {@code /pay/{id}}). */
    public Long createDeposit(Long reservationId, BigDecimal amount) {
        return withRetry("/internal/payments", () -> restClient.post()
                .uri("/internal/payments")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new DepositRequest(reservationId, amount))
                .retrieve()
                .body(Payment.class)).id();
    }

    /** Возврат оплаченного депозита ({@code PAID → REFUNDED}; повтор для REFUNDED — 200). */
    public void refundDeposit(Long paymentId) {
        withRetry("/internal/payments/{id}/refund", () -> restClient.post()
                .uri("/internal/payments/{id}/refund", paymentId)
                .retrieve()
                .body(Payment.class));
    }

    /** Заказ PREORDER к брони. 400 от order (корзина не прошла проверку) → 400 гостю с тем же текстом. */
    public PreorderCreated createPreorder(PreorderRequest request) {
        try {
            PreorderCreated created = restClient.post()
                    .uri("/internal/orders/preorder")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(PreorderCreated.class);
            if (created == null || created.orderId() == null) {
                throw new RestClientException("пустой ответ");
            }
            return created;
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().isSameCodeAs(HttpStatus.BAD_REQUEST)) {
                throw new BadRequestException(detail(e, "Предзаказ не прошёл проверку"));
            }
            log.error("order /internal/orders/preorder ответил {}: {}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new ServiceUnavailableException(UNAVAILABLE);
        } catch (RestClientException e) {
            log.error("order /internal/orders/preorder недоступен", e);
            throw new ServiceUnavailableException(UNAVAILABLE);
        }
    }

    /** Уведомление гостя о брони; ошибки не пробрасываются. */
    public void notify(NotifyRequest request) {
        try {
            restClient.post()
                    .uri("/internal/notify")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException e) {
            log.warn("order /internal/notify не принял уведомление {} по брони: {}", request.event(), e.getMessage());
        }
    }

    /**
     * Отмена предзаказа вместе с бронью (ТЗ §6.6). shortcut: в order.yaml такого вызова ещё нет — контракт
     * {@code POST /internal/orders/{id}/cancel {reason}} предложен в AT-10; до реализации в order сбой только в лог.
     */
    public void cancelPreorder(Long orderId, String reason) {
        try {
            restClient.post()
                    .uri("/internal/orders/{id}/cancel", orderId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new CancelRequest(reason))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException e) {
            log.warn("order не отменил предзаказ {} отменённой брони: {}", orderId, e.getMessage());
        }
    }

    private interface Call<T> {
        T run();
    }

    /** 1 повтор при таймауте и 5xx; 4xx — ошибка настройки или данных, повтор не поможет. Итог неудачи — 503. */
    private <T> T withRetry(String path, Call<T> call) {
        for (int attempt = 1; ; attempt++) {
            try {
                T body = call.run();
                if (body == null) {
                    throw new RestClientException("пустой ответ");
                }
                return body;
            } catch (HttpClientErrorException e) {
                log.error("order {} ответил {}: {}", path, e.getStatusCode(), e.getResponseBodyAsString());
                throw new ServiceUnavailableException(UNAVAILABLE);
            } catch (RestClientException e) {
                if (attempt >= ATTEMPTS) {
                    log.error("order {} недоступен после {} попыток", path, ATTEMPTS, e);
                    throw new ServiceUnavailableException(UNAVAILABLE);
                }
                log.warn("order {}: попытка {} не удалась ({}), повторяем", path, attempt, e.getMessage());
            }
        }
    }

    /** Текст ошибки order (поле detail его ProblemDetail), иначе запасной текст. */
    private static String detail(HttpClientErrorException e, String fallback) {
        try {
            ProblemDetail problem = e.getResponseBodyAs(ProblemDetail.class);
            return problem != null && problem.getDetail() != null ? problem.getDetail() : fallback;
        } catch (RuntimeException unreadable) {
            return fallback;
        }
    }
}
