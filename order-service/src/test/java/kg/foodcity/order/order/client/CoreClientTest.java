package kg.foodcity.order.order.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.order.common.config.CoreClientConfig;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.error.ServiceUnavailableException;
import kg.foodcity.order.order.Station;
import kg.foodcity.order.order.dto.CartItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.retry.annotation.EnableRetry;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Клиент core: контракт запроса/ответа core.yaml, ключ в заголовке, повторы {@code @Retryable} (до 3 попыток, только
 * 5xx и тайм-аут), 503 и проброс 400/404. Клиент берётся из маленького контекста Spring с {@code @EnableRetry}: без
 * прокси аннотация не работает.
 */
class CoreClientTest {

    @Configuration
    @EnableRetry
    static class RetryConfig {
    }

    private AnnotationConfigApplicationContext context;

    private static final String URL = "http://core.test/internal/quote";
    private static final String OK_BODY = """
            {"items":[{"index":0,"dishId":301,"venueId":3,"name":{"kg":"Пайдалуу чайы","ru":"Чай"},
              "station":null,"unitPrice":"190.00","prepMinutes":3,
              "modifiers":[{"groupName":{"kg":"Кошумча","ru":"Добавки"},"optionName":{"kg":"Бал","ru":"Мёд"},
                            "priceDelta":"70.00"}]}],
             "venues":[{"venueId":3,"name":{"kg":"Суусундуктар","ru":"Напитки"},"openAt":true}],
             "table":{"tableId":7,"number":"1-07","hallId":1,"floor":1},
             "errors":[]}""";

    private MockRestServiceServer server;
    private CoreClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = CoreClientConfig.configure(RestClient.builder(), "http://core.test", "secret-key");
        server = MockRestServiceServer.bindTo(builder).build();
        context = new AnnotationConfigApplicationContext();
        context.register(RetryConfig.class);
        context.registerBean(CoreClient.class, () -> new CoreClient(builder.build()));
        context.refresh();
        client = context.getBean(CoreClient.class);
    }

    @AfterEach
    void closeContext() {
        context.close();
    }

    @Test
    void sendsKeyAndParsesSnapshot() {
        server.expect(once(), requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Internal-Key", "secret-key"))
                .andExpect(jsonPath("$.items[0].dishId").value(301))
                .andExpect(jsonPath("$.tableQrToken").value("q7Hn2VdP0xLm4KsR9tYb6WcE1uZa8FgJ"))
                .andExpect(jsonPath("$.at").value("2026-12-21T13:05:00+06:00"))
                .andRespond(withSuccess(OK_BODY, MediaType.APPLICATION_JSON));

        InternalQuoteResponse response = client.quote(request());

        InternalQuoteResponse.QuotedItem item = response.items().getFirst();
        assertThat(item.station()).isNull();
        assertThat(item.unitPrice()).isEqualByComparingTo(new BigDecimal("190.00"));
        assertThat(item.modifiers().getFirst().optionName().ru()).isEqualTo("Мёд");
        assertThat(response.venues().getFirst().openAt()).isTrue();
        assertThat(response.table().floor()).isEqualTo(1);
        assertThat(response.errors()).isEmpty();
        server.verify();
    }

    @Test
    void forwardsGuestLanguageSoCoreAnswersInIt() {
        server.expect(once(), requestTo(URL))
                .andExpect(header("Accept-Language", "kg"))
                .andRespond(withSuccess(OK_BODY, MediaType.APPLICATION_JSON));
        MockHttpServletRequest guest = new MockHttpServletRequest();
        guest.addHeader("Accept-Language", "kg");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(guest));
        try {
            client.quote(request());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
        server.verify();
    }

    @Test
    void retriesOnceAfterTimeout() {
        server.expect(once(), requestTo(URL)).andRespond(withException(new SocketTimeoutException("2 s")));
        server.expect(once(), requestTo(URL)).andRespond(withSuccess(OK_BODY, MediaType.APPLICATION_JSON));

        assertThat(client.quote(request()).items()).hasSize(1);
        server.verify();
    }

    @Test
    void threeFailuresGive503() {
        server.expect(times(3), requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.quote(request())).isInstanceOf(ServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void successAfterTwoServerErrors() {
        server.expect(times(2), requestTo(URL)).andRespond(withServerError());
        server.expect(once(), requestTo(URL)).andRespond(withSuccess(OK_BODY, MediaType.APPLICATION_JSON));

        assertThat(client.quote(request()).items()).hasSize(1);
        server.verify();
    }

    @Test
    void tableIsRetriedButUnknownTableIsNot() {
        String tableUrl = "http://core.test/api/tables/qr-1";
        server.expect(once(), requestTo(tableUrl)).andRespond(withServerError());
        server.expect(once(), requestTo(tableUrl)).andRespond(withSuccess(
                "{\"id\":7,\"number\":\"1-07\",\"capacity\":4,\"hall\":{\"id\":1}}", MediaType.APPLICATION_JSON));
        assertThat(client.table("qr-1").number()).isEqualTo("1-07");
        server.verify();

        server.reset();
        server.expect(once(), requestTo(tableUrl)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> client.table("qr-1")).isInstanceOf(NotFoundException.class);
        server.verify();
    }

    @Test
    void guestErrorsFromCoreArePassedThroughWithoutRetry() {
        server.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"status\":404,\"detail\":\"Стол не найден\"}"));
        assertThatThrownBy(() -> client.quote(request()))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Стол не найден");
        server.verify();

        server.reset();
        server.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> client.quote(request())).isInstanceOf(BadRequestException.class);
        server.verify();
    }

    @Test
    void wrongInternalKeyIs503NotGuestError() {
        server.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> client.quote(request())).isInstanceOf(ServiceUnavailableException.class);
    }

    private static InternalQuoteRequest request() {
        return new InternalQuoteRequest(List.of(new CartItem(301L, 1, List.of(3011L), null)),
                OffsetDateTime.parse("2026-12-21T13:05:00+06:00"), "q7Hn2VdP0xLm4KsR9tYb6WcE1uZa8FgJ");
    }

    // ───────────── deposit-paid (AT-10b) ─────────────

    private static final String DEPOSIT_URL = "http://core.test/internal/reservations/7/deposit-paid";

    @Test
    void depositPaidSendsKeyAndPaymentId() {
        server.expect(once(), requestTo(DEPOSIT_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Internal-Key", "secret-key"))
                .andExpect(jsonPath("$.paymentId").value(9001))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        assertThat(client.depositPaid(7L, 9001L)).isEqualTo(CoreClient.DepositPaidResult.ACCEPTED);
        server.verify();
    }

    @Test
    void depositPaidConflictWithKnownTypeMeansRejected() {
        for (String type : new String[] {"/problems/reservation-cancelled", "https://core.test/problems/payment-mismatch"}) {
            server.reset();
            server.expect(once(), requestTo(DEPOSIT_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body("{\"type\":\"" + type + "\",\"detail\":\"Бронь отменена\"}"));
            assertThat(client.depositPaid(7L, 9001L)).isEqualTo(CoreClient.DepositPaidResult.REJECTED);
        }
    }

    @Test
    void otherConflictMeansRetry() {
        server.expect(once(), requestTo(DEPOSIT_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"type\":\"/problems/conflict\",\"detail\":\"Версия изменилась\"}"));
        assertThat(client.depositPaid(7L, 9001L)).isEqualTo(CoreClient.DepositPaidResult.RETRY);
    }

    @Test
    void depositPaidServerErrorOrTimeoutMeansRetryWithoutSecondAttempt() {
        server.expect(once(), requestTo(DEPOSIT_URL)).andRespond(withServerError());
        assertThat(client.depositPaid(7L, 9001L)).isEqualTo(CoreClient.DepositPaidResult.RETRY);
        server.verify();

        server.reset();
        server.expect(once(), requestTo(DEPOSIT_URL)).andRespond(withException(new SocketTimeoutException("read")));
        assertThat(client.depositPaid(7L, 9001L)).isEqualTo(CoreClient.DepositPaidResult.RETRY);
        server.verify();

        server.reset();
        server.expect(once(), requestTo(DEPOSIT_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertThat(client.depositPaid(7L, 9001L)).isEqualTo(CoreClient.DepositPaidResult.RETRY);
    }
}
