package kg.foodcity.core.booking.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.core.booking.dto.CartItem;
import kg.foodcity.core.common.config.OrderClientConfig;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.ServiceUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Клиент order: контракты order.yaml, ключ в заголовке, повтор только для идемпотентных вызовов, 503 и 400. */
class OrderClientTest {

    private static final String BASE = "http://order.test";

    private MockRestServiceServer server;
    private OrderClient client;

    @BeforeEach
    void setUp() {
        // тот же ObjectMapper, что у Spring Boot: даты ISO-строкой
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        RestClient.Builder builder = OrderClientConfig.configure(RestClient.builder(), BASE, "secret-key")
                .messageConverters(c -> {
                    c.removeIf(MappingJackson2HttpMessageConverter.class::isInstance);
                    c.add(new MappingJackson2HttpMessageConverter(mapper));
                });
        server = MockRestServiceServer.bindTo(builder).build();
        client = new OrderClient(builder.build());
    }

    @Test
    void depositSendsKeyAndMoneyAsStringAndRetriesOnce() {
        server.expect(once(), requestTo(BASE + "/internal/payments"))
                .andRespond(withException(new SocketTimeoutException("2 s")));
        server.expect(once(), requestTo(BASE + "/internal/payments"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Internal-Key", "secret-key"))
                .andExpect(jsonPath("$.reservationId").value(7))
                .andExpect(jsonPath("$.amount").value("4000.00"))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body("""
                        {"id": 9001, "provider": "TRAINING_BANK", "amount": "4000.00", "status": "PENDING"}"""));

        assertThat(client.createDeposit(7L, new BigDecimal("4000.00"), "r".repeat(32))).isEqualTo(9001L);
        server.verify();
    }

    @Test
    void depositFailsWith503AfterTwoErrorsOrOn4xx() {
        server.expect(times(2), requestTo(BASE + "/internal/payments")).andRespond(withServerError());
        assertThatThrownBy(() -> client.createDeposit(7L, BigDecimal.TEN, "r".repeat(32))).isInstanceOf(ServiceUnavailableException.class);
        server.verify();

        // 401/403 — наша настройка ключа → 503
        server.reset();
        server.expect(once(), requestTo(BASE + "/internal/payments/5/refund")).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> client.refundDeposit(5L)).isInstanceOf(ServiceUnavailableException.class);
        server.verify();

        // L7: 404/409 order — осмысленные ошибки, не 503
        server.reset();
        server.expect(once(), requestTo(BASE + "/internal/payments")).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body("{\"detail\": \"Другая сумма\"}"));
        assertThatThrownBy(() -> client.createDeposit(7L, BigDecimal.TEN, "r".repeat(32)))
                .isInstanceOf(kg.foodcity.core.common.error.ConflictException.class).hasMessage("Другая сумма");
        server.verify();
        server.reset();
        server.expect(once(), requestTo(BASE + "/internal/payments/5/refund")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> client.refundDeposit(5L))
                .isInstanceOf(kg.foodcity.core.common.error.NotFoundException.class);
        server.verify();
    }

    /** M1: 409 на возврат (уже возвращён / не оплачен) и на закрытие (уже оплачен) — выполнено, без ошибки. */
    @Test
    void conflictOnRefundAndCancelIsDone() {
        server.expect(once(), requestTo(BASE + "/internal/payments/5/refund")).andRespond(withStatus(HttpStatus.CONFLICT));
        server.expect(once(), requestTo(BASE + "/internal/payments/6/cancel"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Internal-Key", "secret-key"))
                .andRespond(withStatus(HttpStatus.CONFLICT));
        server.expect(once(), requestTo(BASE + "/internal/payments/7/cancel")).andRespond(withStatus(HttpStatus.OK));
        assertThatCode(() -> {
            client.refundDeposit(5L);
            client.cancelDeposit(6L);
            client.cancelDeposit(7L);
        }).doesNotThrowAnyException();
        server.verify();
    }

    @Test
    void refund() {
        server.expect(once(), requestTo(BASE + "/internal/payments/5/refund"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"id\": 5, \"status\": \"REFUNDED\"}", MediaType.APPLICATION_JSON));
        client.refundDeposit(5L);
        server.verify();
    }

    @Test
    void preorderContractAndErrors() {
        OrderClient.PreorderRequest request = new OrderClient.PreorderRequest(7L,
                OffsetDateTime.parse("2026-12-27T19:00:00+06:00"), null, "Айгерим", "+996555123456", "ru", "ONLINE",
                "2-01", List.of(new CartItem(101L, 2, List.of(), null)));
        server.expect(once(), requestTo(BASE + "/internal/orders/preorder"))
                .andExpect(jsonPath("$.reservationId").value(7))
                .andExpect(header("Idempotency-Key", "reservation-7"))
                .andExpect(jsonPath("$.scheduledAt").value("2026-12-27T19:00:00+06:00"))
                .andExpect(jsonPath("$.tableNumber").value("2-01"))
                .andExpect(jsonPath("$.paymentMethod").value("ONLINE"))
                .andExpect(jsonPath("$.items[0].dishId").value(101))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"orderId\": 5012, \"publicToken\": \"t\", \"paymentId\": 9002}"));
        assertThat(client.createPreorder(request).paymentId()).isEqualTo(9002L);
        server.verify();

        // 400 order → 400 гостю с его текстом, без повтора
        server.reset();
        server.expect(once(), requestTo(BASE + "/internal/orders/preorder"))
                .andRespond(withBadRequest().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body("{\"detail\": \"Блюдо закончилось\"}"));
        assertThatThrownBy(() -> client.createPreorder(request))
                .isInstanceOf(BadRequestException.class).hasMessage("Блюдо закончилось");
        server.verify();

        // 5xx — 1 повтор с тем же Idempotency-Key, потом 503
        server.reset();
        server.expect(times(2), requestTo(BASE + "/internal/orders/preorder"))
                .andExpect(header("Idempotency-Key", "reservation-7")).andRespond(withServerError());
        assertThatThrownBy(() -> client.createPreorder(request)).isInstanceOf(ServiceUnavailableException.class);
        server.verify();
    }

    /** M2: отмена по id брони; 404 «нет предзаказа» — ок; 5xx — 1 повтор и 503 (повторит планировщик). */
    @Test
    void cancelByReservation() {
        server.expect(once(), requestTo(BASE + "/internal/orders/cancel-by-reservation"))
                .andExpect(jsonPath("$.reservationId").value(7))
                .andExpect(jsonPath("$.reason").value("Сервис заказов недоступен"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        client.cancelPreorderByReservation(7L, "Сервис заказов недоступен");
        server.verify();

        server.reset();
        server.expect(times(2), requestTo(BASE + "/internal/orders/cancel-by-reservation"))
                .andRespond(withServerError());
        assertThatThrownBy(() -> client.cancelPreorderByReservation(7L, "x"))
                .isInstanceOf(ServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void notifyAndPreorderCancelNeverThrow() {
        server.expect(once(), requestTo(BASE + "/internal/notify"))
                .andExpect(jsonPath("$.reservationToken").value("tok"))
                .andExpect(jsonPath("$.event").value("CONFIRMED"))
                .andExpect(jsonPath("$.reservationStatus").value("CONFIRMED"))
                .andRespond(withStatus(HttpStatus.ACCEPTED));
        client.notify(new OrderClient.NotifyRequest("tok", null, "CONFIRMED", "CONFIRMED", "ru"));
        server.verify();

        server.reset();
        server.expect(once(), requestTo(BASE + "/internal/notify")).andRespond(withServerError());
        server.expect(once(), requestTo(BASE + "/internal/orders/5012/cancel"))
                .andExpect(jsonPath("$.reason").value("Отменена гостем"))
                .andExpect(jsonPath("$.reservationId").value(7))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(once(), requestTo(BASE + "/internal/orders/5013/cancel"))
                .andRespond(withSuccess("{\"notCancelled\": [{\"venueOrderId\": 1, \"status\": \"COOKING\"}]}",
                        MediaType.APPLICATION_JSON));
        assertThatCode(() -> {
            client.notify(new OrderClient.NotifyRequest("tok", null, "REMINDER", "CONFIRMED", "ru"));
            client.cancelPreorder(5012L, 7L, "Отменена гостем");
            client.cancelPreorder(5013L, 7L, "Отменена гостем");
        }).doesNotThrowAnyException();
        server.verify();
    }
}
