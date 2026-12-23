package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kg.foodcity.order.order.client.CoreClient.DepositPaidResult;
import kg.foodcity.order.payment.DepositNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Бронь на стороне order (AT-10b): deposit-paid в core после оплаты депозита (повтор, 409 → возврат), аннулирование
 * депозита, предзаказ брони с Idempotency-Key, отмена предзаказа вместе с бронью.
 */
class BookingOrderApiTest extends OrderApiTestBase {

    private static final String INTERNAL_KEY = "test-only-internal-key-at-least-32-chars";
    private static final String DEPOSIT = "{\"reservationId\":42,\"amount\":\"6000.00\"}";

    @Autowired
    DepositNotifier depositNotifier;

    @Autowired
    Clock clock;

    @BeforeEach
    void coreAnswers() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), table(1)));
    }

    // ───────────── deposit-paid ─────────────

    @Test
    void paidDepositIsReportedToCoreOnce() throws Exception {
        int id = createDeposit();
        when(coreClient.depositPaid(42L, (long) id)).thenReturn(DepositPaidResult.ACCEPTED);

        confirmInBank(id);

        verify(coreClient).depositPaid(42L, (long) id);
        assertThat(notified(id)).isTrue();
        depositNotifier.retryUnnotified();
        verify(coreClient, times(1)).depositPaid(anyLong(), anyLong());
    }

    @Test
    void coreUnavailableIsRetriedBySchedulerUntilAccepted() throws Exception {
        int id = createDeposit();
        when(coreClient.depositPaid(42L, (long) id))
                .thenReturn(DepositPaidResult.RETRY, DepositPaidResult.RETRY, DepositPaidResult.ACCEPTED);

        confirmInBank(id);
        assertThat(notified(id)).isFalse();
        assertThat(paymentStatus(id)).isEqualTo("PAID");

        depositNotifier.retryUnnotified();
        assertThat(notified(id)).isFalse();
        depositNotifier.retryUnnotified();
        assertThat(notified(id)).isTrue();
        assertThat(paymentStatus(id)).isEqualTo("PAID");
    }

    @Test
    void coreConflictRefundsDeposit() throws Exception {
        int id = createDeposit();
        when(coreClient.depositPaid(42L, (long) id)).thenReturn(DepositPaidResult.REJECTED);

        confirmInBank(id);

        assertThat(paymentStatus(id)).isEqualTo("REFUNDED");
        assertThat(notified(id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM bank_payment", BigDecimal.class))
                .isEqualByComparingTo("6000.00");
        // повторный запуск не возвращает второй раз и core больше не зовёт
        depositNotifier.retryUnnotified();
        verify(coreClient, times(1)).depositPaid(anyLong(), anyLong());
    }

    // ───────────── аннулирование депозита ─────────────

    @Test
    void pendingDepositIsCancelledAndLatePaymentRefunded() throws Exception {
        int id = createDeposit();
        mvc.perform(post("/internal/payments/{id}/cancel", id)).andExpect(status().isForbidden());

        internal(post("/internal/payments/{id}/cancel", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));
        internal(post("/internal/payments/{id}/cancel", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));

        // гость всё же оплатил аннулированный депозит в банке — деньги сразу возвращаются, core не зовём
        confirmInBank(id);
        assertThat(paymentStatus(id)).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM bank_payment", BigDecimal.class))
                .isEqualByComparingTo("6000.00");
        verify(coreClient, never()).depositPaid(anyLong(), anyLong());
        internal(post("/internal/payments/{id}/cancel", 999_999)).andExpect(status().isNotFound());
    }

    @Test
    void paidDepositCannotBeCancelled() throws Exception {
        int id = createDeposit();
        when(coreClient.depositPaid(42L, (long) id)).thenReturn(DepositPaidResult.ACCEPTED);
        confirmInBank(id);

        internal(post("/internal/payments/{id}/cancel", id)).andExpect(status().isConflict());
        assertThat(paymentStatus(id)).isEqualTo("PAID");
    }

    // ───────────── предзаказ брони ─────────────

    @Test
    void preorderIsCreatedOnceByIdempotencyKey() throws Exception {
        String body = preorder(7, "CASH");
        mvc.perform(post("/internal/orders/preorder").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        String created = createPreorder(body, "reservation-7").andExpect(status().isCreated())
                .andExpect(jsonPath("$.publicToken").isString())
                .andExpect(jsonPath("$.paymentId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        Integer orderId = JsonPath.read(created, "$.orderId");

        assertThat(jdbc.queryForMap("SELECT type, reservation_id, table_number, customer_id, payment_status FROM orders"))
                .containsEntry("type", "PREORDER").containsEntry("reservation_id", 7L)
                .containsEntry("table_number", "2-01").containsEntry("customer_id", 15L)
                .containsEntry("payment_status", "UNPAID");
        assertThat(jdbc.queryForList("SELECT status FROM venue_order", String.class)).containsOnly("SCHEDULED");

        // повтор core с тем же ключом (и без ключа — ключ по брони) — тот же заказ
        createPreorder(body, "reservation-7").andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(orderId));
        createPreorder(body, null).andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(orderId));
        createPreorder(preorder(7, "ONLINE"), "reservation-7").andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isEqualTo(1);
    }

    @Test
    void onlinePreorderGetsPayment() throws Exception {
        createPreorder(preorder(8, "ONLINE"), null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentId").isNumber());
        assertThat(jdbc.queryForList("SELECT status FROM venue_order", String.class)).containsOnly("AWAITING_PAYMENT");
    }

    @Test
    void invalidPreorderIs400() throws Exception {
        createPreorder("{\"reservationId\":7}", null).andExpect(status().isBadRequest());
        createPreorder(preorder(7, "CASH"), "x".repeat(37)).andExpect(status().isBadRequest());
    }

    // ───────────── отмена предзаказа ─────────────

    @Test
    void cancelPreorderCancelsNotStartedVenueOrders() throws Exception {
        long orderId = preorderId(preorder(7, "CASH"));
        long first = jdbc.queryForObject("SELECT min(id) FROM venue_order", Long.class);
        // одна точка уже готовит — её подзаказ не трогаем
        jdbc.update("UPDATE venue_order SET status = 'COOKING' WHERE id = ?", first);

        cancel(orderId, "{\"reason\":\"Отменена гостем\"}").andExpect(status().isNoContent());

        assertThat(jdbc.queryForList("SELECT status FROM venue_order ORDER BY id", String.class))
                .containsExactly("COOKING", "CANCELLED");
        assertThat(jdbc.queryForObject("SELECT cancel_reason FROM venue_order WHERE id <> ?", String.class, first))
                .isEqualTo("Отменена гостем");
        int history = jdbc.queryForObject("SELECT count(*) FROM status_history", Integer.class);
        cancel(orderId, "{\"reason\":\"Отменена гостем\"}").andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM status_history", Integer.class)).isEqualTo(history);
    }

    @Test
    void cancelPreorderErrors() throws Exception {
        long orderId = preorderId(preorder(7, "CASH"));
        mvc.perform(post("/internal/orders/{id}/cancel", orderId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"x\"}")).andExpect(status().isForbidden());
        cancel(orderId, "{\"reason\":\" \"}").andExpect(status().isBadRequest());
        cancel(999_999, "{\"reason\":\"x\"}").andExpect(status().isNotFound());

        String guestOrder = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(CreateOrderApiTest.dineIn("CASH", "+996555700001")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        cancel(((Integer) JsonPath.read(guestOrder, "$.id")).longValue(), "{\"reason\":\"x\"}")
                .andExpect(status().isConflict());
    }

    @Test
    void cancelPaidPreorderRefundsMoney() throws Exception {
        String created = createPreorder(preorder(9, "ONLINE"), null).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long orderId = ((Integer) JsonPath.read(created, "$.orderId")).longValue();
        int paymentId = JsonPath.read(created, "$.paymentId");
        confirmInBank(paymentId);
        assertThat(paymentStatus(paymentId)).isEqualTo("PAID");

        cancel(orderId, "{\"reason\":\"Бронь отменена\"}").andExpect(status().isNoContent());

        assertThat(paymentStatus(paymentId)).isEqualTo("REFUNDED");
        assertThat(jdbc.queryForObject("SELECT payment_status FROM orders", String.class)).isEqualTo("REFUNDED");
    }

    // ───────────── помощники ─────────────

    private String preorder(long reservationId, String payment) {
        return """
                {"reservationId":%d,"scheduledAt":"%s","customerId":15,"customerName":"Айгерим",
                 "phone":"+996555123456","lang":"ru","paymentMethod":"%s","tableNumber":"2-01",
                 "items":[{"dishId":101,"qty":1,"optionIds":[],"comment":null},{"dishId":201,"qty":1}]}"""
                .formatted(reservationId, OffsetDateTime.now(clock).plusDays(1), payment);
    }

    private ResultActions createPreorder(String body, String key) throws Exception {
        var request = post("/internal/orders/preorder").header("X-Internal-Key", INTERNAL_KEY)
                .contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(key != null ? request.header("Idempotency-Key", key) : request);
    }

    private long preorderId(String body) throws Exception {
        String created = createPreorder(body, null).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Integer) JsonPath.read(created, "$.orderId")).longValue();
    }

    private ResultActions cancel(long orderId, String body) throws Exception {
        return internal(post("/internal/orders/{id}/cancel", orderId).contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private int createDeposit() throws Exception {
        String created = internal(post("/internal/payments").contentType(MediaType.APPLICATION_JSON).content(DEPOSIT))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(created, "$.id");
    }

    private ResultActions internal(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("X-Internal-Key", INTERNAL_KEY));
    }

    /** Банк подтверждает оплату и синхронно шлёт callback по HTTP. */
    private void confirmInBank(int paymentId) throws Exception {
        String bankId = jdbc.queryForObject("SELECT provider_ref FROM payment WHERE id = ?", String.class, paymentId);
        mvc.perform(post("/bank/api/payments/{id}/confirm", bankId)).andExpect(status().isOk());
    }

    private String paymentStatus(int paymentId) {
        return jdbc.queryForObject("SELECT status FROM payment WHERE id = ?", String.class, paymentId);
    }

    private boolean notified(int paymentId) {
        return jdbc.queryForObject("SELECT deposit_notified_at IS NOT NULL FROM payment WHERE id = ?", Boolean.class,
                paymentId);
    }
}
