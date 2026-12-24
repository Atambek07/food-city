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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.UUID;
import kg.foodcity.order.order.client.CoreClient.DepositPaidResult;
import kg.foodcity.order.payment.DepositNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Бронь на стороне order (AT-10b): deposit-paid в core после оплаты депозита (повтор, 409 → возврат), аннулирование
 * депозита, предзаказ брони с Idempotency-Key, отмена предзаказа вместе с бронью.
 */
@ExtendWith(OutputCaptureExtension.class)
class BookingOrderApiTest extends OrderApiTestBase {

    private static final String INTERNAL_KEY = "test-only-internal-key-at-least-32-chars";
    private static final String DEPOSIT = "{\"reservationId\":42,\"amount\":\"6000.00\",\"reservationToken\":\"TTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTT\"}";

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
    void paidDepositIsReportedToCoreBySchedulerOnce() throws Exception {
        int id = createDeposit();
        when(coreClient.depositPaid(42L, (long) id)).thenReturn(DepositPaidResult.ACCEPTED);

        confirmInBank(id);
        // поток callback банка core не ждёт: отправляет планировщик
        verify(coreClient, never()).depositPaid(anyLong(), anyLong());

        depositNotifier.sendDue();
        assertThat(notified(id)).isTrue();
        depositNotifier.sendDue();
        verify(coreClient, times(1)).depositPaid(anyLong(), anyLong());
    }

    @Test
    void coreUnavailableIsRetriedWithBackoffUntilAccepted() throws Exception {
        int id = createDeposit();
        when(coreClient.depositPaid(42L, (long) id))
                .thenReturn(DepositPaidResult.RETRY, DepositPaidResult.ACCEPTED);
        confirmInBank(id);

        depositNotifier.sendDue();
        assertThat(notified(id)).isFalse();
        assertThat(jdbc.queryForObject("SELECT deposit_notify_attempts FROM payment", Integer.class)).isEqualTo(1);
        // срок повтора (через 1 мин) не подошёл — core не зовём
        depositNotifier.sendDue();
        verify(coreClient, times(1)).depositPaid(anyLong(), anyLong());

        jdbc.update("UPDATE payment SET deposit_next_retry_at = now() - interval '1 second'");
        depositNotifier.sendDue();
        assertThat(notified(id)).isTrue();
        assertThat(paymentStatus(id)).isEqualTo("PAID");
    }

    @Test
    void after60AttemptsRetriesContinueAndErrorIsLoggedOnce(CapturedOutput output) throws Exception {
        int id = createDeposit();
        when(coreClient.depositPaid(42L, (long) id)).thenReturn(DepositPaidResult.RETRY, DepositPaidResult.RETRY,
                DepositPaidResult.ACCEPTED);
        confirmInBank(id);
        jdbc.update("UPDATE payment SET deposit_notify_attempts = 59");

        depositNotifier.sendDue();
        OffsetDateTime failedAt = jdbc.queryForObject("SELECT deposit_notify_failed_at FROM payment",
                OffsetDateTime.class);
        assertThat(failedAt).isNotNull();
        // повторы продолжаются раз в час
        assertThat(jdbc.queryForObject("SELECT deposit_next_retry_at > now() + interval '59 minutes' FROM payment",
                Boolean.class)).isTrue();

        jdbc.update("UPDATE payment SET deposit_next_retry_at = now() - interval '1 second'");
        depositNotifier.sendDue();
        assertThat(jdbc.queryForObject("SELECT deposit_notify_attempts FROM payment", Integer.class)).isEqualTo(61);
        assertThat(jdbc.queryForObject("SELECT deposit_notify_failed_at FROM payment", OffsetDateTime.class))
                .isEqualTo(failedAt);

        jdbc.update("UPDATE payment SET deposit_next_retry_at = now() - interval '1 second'");
        depositNotifier.sendDue();
        assertThat(notified(id)).isTrue();
        verify(coreClient, times(3)).depositPaid(anyLong(), anyLong());
        assertThat(output.getAll().split("нужен человек", -1)).hasSize(2);
    }

    @Test
    void coreConflictRefundsDeposit() throws Exception {
        int id = createDeposit();
        when(coreClient.depositPaid(42L, (long) id)).thenReturn(DepositPaidResult.REJECTED);
        confirmInBank(id);

        depositNotifier.sendDue();

        assertThat(paymentStatus(id)).isEqualTo("REFUNDED");
        assertThat(notified(id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM bank_payment", BigDecimal.class))
                .isEqualByComparingTo("6000.00");
        depositNotifier.sendDue();
        verify(coreClient, times(1)).depositPaid(anyLong(), anyLong());
    }

    @Test
    void parallelConflictsRefundOnce() throws Exception {
        int id = createDeposit();
        when(coreClient.depositPaid(42L, (long) id)).thenReturn(DepositPaidResult.REJECTED);
        confirmInBank(id);

        parallel(() -> {
            depositNotifier.sendDue();
            return null;
        });

        verify(coreClient, times(2)).depositPaid(anyLong(), anyLong());
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM payment", BigDecimal.class))
                .isEqualByComparingTo("6000.00");
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM bank_payment", BigDecimal.class))
                .isEqualByComparingTo("6000.00");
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
        confirmInBank(id);

        // оплаченный не аннулируется: деньги вернутся через deposit-paid → 409 отмены брони → возврат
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

        // ключ потерян (другой ключ в БД) — живой предзаказ брони всё равно один: UNIQUE → тот же заказ или 409
        jdbc.update("UPDATE orders SET idempotency_key = 'legacy'");
        createPreorder(body, null).andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(orderId));
        createPreorder(preorder(7, "ONLINE"), null).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isEqualTo(1);
    }

    @Test
    void parallelPreordersWithOneKeyCreateOneOrder() throws Exception {
        String body = preorder(7, "CASH");
        List<Integer> codes = parallel(() -> createPreorder(body, "reservation-7").andReturn().getResponse().getStatus());
        assertThat(codes).containsExactlyInAnyOrder(201, 200);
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
        createPreorder(preorder(7, "CASH"), UUID.randomUUID().toString()).andExpect(status().isBadRequest());
        createPreorder(preorder(7, "CASH"), "reservation-8").andExpect(status().isBadRequest());
    }

    // ───────────── отмена предзаказа ─────────────

    @Test
    void cancelPreorderCancelsNotStartedVenueOrders() throws Exception {
        long orderId = preorderId(preorder(7, "CASH"));
        long first = jdbc.queryForObject("SELECT min(id) FROM venue_order", Long.class);
        // одна точка уже готовит — её подзаказ не трогаем и называем в ответе
        jdbc.update("UPDATE venue_order SET status = 'COOKING' WHERE id = ?", first);

        cancel(orderId, 7, "Отменена гостем").andExpect(status().isOk())
                .andExpect(jsonPath("$.notCancelled.length()").value(1))
                .andExpect(jsonPath("$.notCancelled[0]").value(first));

        assertThat(jdbc.queryForList("SELECT status FROM venue_order ORDER BY id", String.class))
                .containsExactly("COOKING", "CANCELLED");
        assertThat(jdbc.queryForObject("SELECT cancel_reason FROM venue_order WHERE id <> ?", String.class, first))
                .isEqualTo("Отменена гостем");
        int history = jdbc.queryForObject("SELECT count(*) FROM status_history", Integer.class);
        cancel(orderId, 7, "Отменена гостем").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM status_history", Integer.class)).isEqualTo(history);
    }

    @Test
    void cancelByReservationWhenOrderIdIsUnknown() throws Exception {
        preorderId(preorder(7, "CASH"));

        cancelByReservation(7, "Ответ на preorder потерян").andExpect(status().isOk())
                .andExpect(jsonPath("$.notCancelled").isEmpty());
        assertThat(jdbc.queryForList("SELECT status FROM venue_order", String.class)).containsOnly("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT status FROM orders", String.class)).isEqualTo("CANCELLED");
        cancelByReservation(7, "повтор").andExpect(status().isOk()).andExpect(jsonPath("$.notCancelled").isEmpty());
        cancelByReservation(8, "нет предзаказа").andExpect(status().isNotFound());
        mvc.perform(post("/internal/orders/cancel-by-reservation").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reservationId\":7,\"reason\":\"x\"}")).andExpect(status().isForbidden());
    }

    @Test
    void cancelPreorderErrors() throws Exception {
        long orderId = preorderId(preorder(7, "CASH"));
        mvc.perform(post("/internal/orders/{id}/cancel", orderId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reservationId\":7,\"reason\":\"x\"}")).andExpect(status().isForbidden());
        cancel(orderId, 7, " ").andExpect(status().isBadRequest());
        internal(post("/internal/orders/{id}/cancel", orderId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"x\"}")).andExpect(status().isBadRequest());
        cancel(999_999, 7, "x").andExpect(status().isNotFound());
        // бронь не та — 409, ничего не отменено
        cancel(orderId, 8, "x").andExpect(status().isConflict());
        assertThat(jdbc.queryForList("SELECT status FROM venue_order", String.class)).containsOnly("SCHEDULED");

        String guestOrder = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(CreateOrderApiTest.dineIn("CASH", "+996555700001")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        cancel(((Integer) JsonPath.read(guestOrder, "$.id")).longValue(), 7, "x").andExpect(status().isConflict());
    }

    @Test
    void cancelPaidPreorderRefundsMoney() throws Exception {
        String created = createPreorder(preorder(9, "ONLINE"), null).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long orderId = ((Integer) JsonPath.read(created, "$.orderId")).longValue();
        int paymentId = JsonPath.read(created, "$.paymentId");
        confirmInBank(paymentId);
        assertThat(paymentStatus(paymentId)).isEqualTo("PAID");

        cancel(orderId, 9, "Бронь отменена").andExpect(status().isOk());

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

    private ResultActions cancel(long orderId, long reservationId, String reason) throws Exception {
        return internal(post("/internal/orders/{id}/cancel", orderId).contentType(MediaType.APPLICATION_JSON)
                .content(cancelBody(reservationId, reason)));
    }

    private ResultActions cancelByReservation(long reservationId, String reason) throws Exception {
        return internal(post("/internal/orders/cancel-by-reservation").contentType(MediaType.APPLICATION_JSON)
                .content(cancelBody(reservationId, reason)));
    }

    private static String cancelBody(long reservationId, String reason) {
        return "{\"reservationId\":" + reservationId + ",\"reason\":\"" + reason + "\"}";
    }

    /** Два одновременных вызова (старт по защёлке); результаты обоих. */
    private <T> List<T> parallel(Callable<T> call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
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
