package kg.foodcity.core.booking.client;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.core.booking.dto.CartItem;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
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
 * Вызовы order-service для брони (architecture.md §4): депозит (№5), возврат (№7), закрытие неоплаченного депозита,
 * предзаказ (№3) и его отмена, уведомление (№4). Таймаут 2 с — OrderClientConfig. Контракты — order.yaml и
 * features/AT-10-booking.md. Вызовы делаются вне транзакций брони (ревью PR #16): блокировки БД на время HTTP не
 * держатся.
 * <p>
 * Все вызовы с телом-результатом идемпотентны на стороне order (депозит — по брони, предзаказ — по
 * {@code Idempotency-Key: reservation-<id>}, возврат и закрытие — по платежу), поэтому 1 повтор при таймауте или 5xx
 * (ТЗ §8). 400/404/409 order — осмысленный ответ, а не «сервис недоступен»: та же ошибка с текстом order.
 * Уведомление — «выстрелил и забыл»: сбой только в лог. Отмена предзаказа повторяется планировщиком (флаг в брони).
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

    public record DepositRequest(Long reservationId, @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
            String reservationToken) {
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

    /** Тело отмены предзаказа (оба вызова AT-10b). */
    public record CancelRequest(String reason, Long reservationId) {
    }

    /** Ответ отмены предзаказа: подзаказы, которые кухня уже готовит и отменить нельзя. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CancelResult(List<Object> notCancelled) {
    }

    /**
     * Платёж депозита в учебном банке → id платежа. Токен брони order хранит у платежа: по нему гость открывает
     * {@code /pay/{id}?token=} (AT-10c).
     */
    public Long createDeposit(Long reservationId, BigDecimal amount, String reservationToken) {
        return withRetry("/internal/payments", () -> restClient.post()
                .uri("/internal/payments")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new DepositRequest(reservationId, amount, reservationToken))
                .retrieve()
                .body(Payment.class)).id();
    }

    /**
     * Возврат оплаченного депозита ({@code PAID → REFUNDED}; повтор для REFUNDED — 200). 409 order (платёж не
     * {@code PAID}: уже возвращён или не был оплачен) — вернуть нечего, считаем выполненным.
     */
    public void refundDeposit(Long paymentId) {
        try {
            withRetry("/internal/payments/{id}/refund", () -> restClient.post()
                    .uri("/internal/payments/{id}/refund", paymentId)
                    .retrieve()
                    .body(Payment.class));
        } catch (ConflictException e) {
            log.info("order: депозит {} вернуть нельзя ({}) — считаем закрытым", paymentId, e.getMessage());
        }
    }

    /**
     * Закрыть неоплаченный платёж депозита ({@code PENDING → EXPIRED}; AT-10b). 409 — платёж уже оплачен: тогда order
     * сообщит {@code deposit-paid}, получит 409 по отменённой брони и вернёт деньги сам (контракт AT-10/AT-10b).
     */
    public void cancelDeposit(Long paymentId) {
        try {
            withRetry("/internal/payments/{id}/cancel", () -> restClient.post()
                    .uri("/internal/payments/{id}/cancel", paymentId)
                    .retrieve()
                    .toBodilessEntity());
        } catch (ConflictException e) {
            log.info("order: депозит {} не закрыт ({}) — поздняя оплата вернётся через deposit-paid → 409",
                    paymentId, e.getMessage());
        }
    }

    /** Заказ PREORDER к брони; {@code Idempotency-Key: reservation-<id>} делает повтор безопасным. */
    public PreorderCreated createPreorder(PreorderRequest request) {
        PreorderCreated created = withRetry("/internal/orders/preorder", () -> restClient.post()
                .uri("/internal/orders/preorder")
                .header("Idempotency-Key", "reservation-" + request.reservationId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(PreorderCreated.class));
        if (created.orderId() == null) {
            throw new ServiceUnavailableException(UNAVAILABLE);
        }
        return created;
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
     * Отмена предзаказа вместе с бронью (ТЗ §6.6, AT-10b): {@code POST /internal/orders/{id}/cancel
     * {reason, reservationId}} → {@code {"notCancelled": [...]}}. Непустой список — кухня уже готовит, предзаказ
     * отменён частично: warn в лог (⚠ кто платит за приготовленное — решает владелец). 404 — предзаказа нет, отменять
     * нечего. Недоступность → 503 (повторит планировщик).
     */
    public void cancelPreorder(Long orderId, Long reservationId, String reason) {
        cancelOrders("/internal/orders/" + orderId + "/cancel", new CancelRequest(reason, reservationId), reservationId);
    }

    /**
     * Отмена предзаказа по id брони, когда id заказа неизвестен — ответ preorder потерялся (AT-10b):
     * {@code POST /internal/orders/cancel-by-reservation {reservationId, reason}}; 404 «нет предзаказа» — ок.
     */
    public void cancelPreorderByReservation(Long reservationId, String reason) {
        cancelOrders("/internal/orders/cancel-by-reservation", new CancelRequest(reason, reservationId), reservationId);
    }

    private void cancelOrders(String path, CancelRequest body, Long reservationId) {
        try {
            CancelResult result = withRetry(path, () -> restClient.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toEntity(CancelResult.class)).getBody();
            if (result != null && result.notCancelled() != null && !result.notCancelled().isEmpty()) {
                log.warn("Бронь {}: предзаказ отменён частично, кухня уже готовит: {}", reservationId,
                        result.notCancelled());
            }
        } catch (NotFoundException e) {
            log.info("Бронь {}: предзаказа в order нет — отменять нечего", reservationId);
        }
    }

    private interface Call<T> {
        T run();
    }

    /**
     * 1 повтор при таймауте и 5xx; 4xx повтор не исправит. 400/404/409 → та же ошибка с текстом order, прочие 4xx
     * (401/403 — неверный INTERNAL_KEY, наша настройка) и итог неудачи → 503.
     */
    private <T> T withRetry(String path, Call<T> call) {
        for (int attempt = 1; ; attempt++) {
            try {
                T body = call.run();
                if (body == null) {
                    throw new RestClientException("пустой ответ");
                }
                return body;
            } catch (HttpClientErrorException e) {
                throw clientError(path, e);
            } catch (RestClientException e) {
                if (attempt >= ATTEMPTS) {
                    log.error("order {} недоступен после {} попыток", path, ATTEMPTS, e);
                    throw new ServiceUnavailableException(UNAVAILABLE);
                }
                log.warn("order {}: попытка {} не удалась ({}), повторяем", path, attempt, e.getMessage());
            }
        }
    }

    private static RuntimeException clientError(String path, HttpClientErrorException e) {
        if (e.getStatusCode().isSameCodeAs(HttpStatus.BAD_REQUEST)) {
            return new BadRequestException(detail(e, "order отклонил запрос"));
        }
        if (e.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
            return new NotFoundException(detail(e, "order не нашёл объект"));
        }
        if (e.getStatusCode().isSameCodeAs(HttpStatus.CONFLICT)) {
            return new ConflictException(detail(e, "order: действие недоступно"));
        }
        log.error("order {} ответил {}: {}", path, e.getStatusCode(), e.getResponseBodyAsString());
        return new ServiceUnavailableException(UNAVAILABLE);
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
