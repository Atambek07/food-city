package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kg.foodcity.order.bank.BankCallbackSender;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.security.Hmac;
import kg.foodcity.order.payment.PaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Онлайн-оплата учебным банком (ТЗ §6.7, ADR 0003): платёж, страница банка, callback с HMAC, идемпотентность,
 * автоотмена, возврат при отмене, депозит брони. Callback идёт по настоящему HTTP на порт теста.
 */
class PaymentApiTest extends OrderApiTestBase {

    private static final byte[] SECRET = "test-only-bank-hmac-secret-at-least-32-chars".getBytes(StandardCharsets.UTF_8);
    private static final String INTERNAL_KEY = "test-only-internal-key-at-least-32-chars";

    @Autowired
    PaymentService paymentService;

    @Autowired
    OrderStatusService statusService;

    @Autowired
    OrderService orderService;

    @Autowired
    BankCallbackSender callbackSender;

    @Autowired
    Clock clock;

    @LocalServerPort
    int port;

    private int phone;

    @BeforeEach
    void coreAnswers() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), table(1)));
    }

    // ───────────── платёж и банк ─────────────

    @Test
    void onlineOrderGetsPendingPaymentInTrainingBank() throws Exception {
        Online o = createOnline();

        mvc.perform(get("/api/orders/{token}", o.token))
                .andExpect(jsonPath("$.paymentStatus").value("PENDING"))
                .andExpect(jsonPath("$.paymentId").value(o.paymentId));
        mvc.perform(get("/api/payments/{id}", o.paymentId).param("token", o.token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("TRAINING_BANK"))
                .andExpect(jsonPath("$.amount").value("940.00"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.bankPaymentId").value(o.bankId));
        assertThat(o.bankId).hasSize(22);
        mvc.perform(get("/bank/api/payments/{id}", o.bankId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value("940.00"))
                .andExpect(jsonPath("$.merchantName").value("Food City"))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void paymentWithoutOrderTokenIsNotFound() throws Exception {
        Online o = createOnline();

        mvc.perform(get("/api/payments/{id}", o.paymentId)).andExpect(status().isNotFound());
        mvc.perform(get("/api/payments/{id}", o.paymentId).param("token", "B".repeat(32)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/bank/api/payments/{id}", "nope")).andExpect(status().isNotFound());
    }

    @Test
    void bankConfirmSendsSignedCallbackAndOrderGoesToKitchen() throws Exception {
        Online o = createOnline();

        mvc.perform(post("/bank/api/payments/{id}/confirm", o.bankId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        mvc.perform(get("/api/orders/{token}", o.token))
                .andExpect(jsonPath("$.paymentStatus").value("PAID"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.venueOrders[*].status", everyItem(is("NEW"))));
        assertThat(paymentStatus(o)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT callback_sent_at IS NOT NULL FROM bank_payment", Boolean.class)).isTrue();
        mvc.perform(post("/bank/api/payments/{id}/confirm", o.bankId)).andExpect(status().isConflict());
    }

    @Test
    void declinedPaymentCanBeRetriedUntilTimeout() throws Exception {
        Online o = createOnline();

        mvc.perform(post("/bank/api/payments/{id}/decline", o.bankId))
                .andExpect(jsonPath("$.status").value("FAILED"));
        assertThat(paymentStatus(o)).isEqualTo("FAILED");
        mvc.perform(get("/api/orders/{token}", o.token))
                .andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"))
                .andExpect(jsonPath("$.paymentStatus").value("UNPAID"));

        String retry = mvc.perform(post("/api/orders/{token}/payment", o.token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        Integer newId = JsonPath.read(retry, "$.id");
        mvc.perform(get("/api/orders/{token}", o.token))
                .andExpect(jsonPath("$.paymentId").value(newId))
                .andExpect(jsonPath("$.paymentStatus").value("PENDING"));
        mvc.perform(post("/api/orders/{token}/payment", o.token)).andExpect(status().isConflict());
    }

    // ───────────── callback: подпись и идемпотентность ─────────────

    @Test
    void forgedCallbackIsRejected() throws Exception {
        Online o = createOnline();
        byte[] body = callbackBody(o, "PAID", now());

        sendCallback(body, "0".repeat(64)).andExpect(status().isForbidden());
        sendCallback(body, null).andExpect(status().isForbidden());
        // подпись другим ключом
        sendCallback(body, Hmac.sha256Hex("wrong-secret".getBytes(StandardCharsets.UTF_8), body))
                .andExpect(status().isForbidden());
        // подпись верная, но тело изменили после подписи (сумма 1 сом)
        byte[] tampered = new String(body, StandardCharsets.UTF_8).replace("940.00", "1.00")
                .getBytes(StandardCharsets.UTF_8);
        sendCallback(tampered, sign(body)).andExpect(status().isForbidden());
        // перехваченный старый callback
        byte[] stale = callbackBody(o, "PAID", now().minusMinutes(6));
        sendCallback(stale, sign(stale)).andExpect(status().isForbidden());

        assertThat(paymentStatus(o)).isEqualTo("PENDING");
        mvc.perform(get("/api/orders/{token}", o.token)).andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"));
    }

    @Test
    void signedCallbackThatDoesNotMatchPaymentIs400() throws Exception {
        Online o = createOnline();
        byte[] wrongAmount = ("{\"bankPaymentId\":\"" + o.bankId + "\",\"merchantRef\":\"" + o.paymentId
                + "\",\"amount\":\"1.00\",\"status\":\"PAID\",\"timestamp\":\"" + now() + "\"}")
                .getBytes(StandardCharsets.UTF_8);

        sendCallback(wrongAmount, sign(wrongAmount)).andExpect(status().isBadRequest());
        sendCallback("not json".getBytes(StandardCharsets.UTF_8), sign("not json".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest());
        assertThat(paymentStatus(o)).isEqualTo("PENDING");
    }

    @Test
    void repeatedCallbackChangesNothing() throws Exception {
        Online o = createOnline();
        byte[] paid = callbackBody(o, "PAID", now());

        sendCallback(paid, sign(paid)).andExpect(status().isOk());
        int history = historyCount();
        sendCallback(paid, sign(paid)).andExpect(status().isOk());
        byte[] failedLater = callbackBody(o, "FAILED", now());
        sendCallback(failedLater, sign(failedLater)).andExpect(status().isOk());

        assertThat(historyCount()).isEqualTo(history);
        assertThat(paymentStatus(o)).isEqualTo("PAID");
        mvc.perform(get("/api/orders/{token}", o.token)).andExpect(jsonPath("$.paymentStatus").value("PAID"));
    }

    @Test
    void parallelCallbacksPayOnce() throws Exception {
        Online o = createOnline();
        byte[] paid = callbackBody(o, "PAID", now());

        List<Object> outcomes = runTogether(List.of(
                () -> call(() -> paymentService.handleCallback(paid, sign(paid))),
                () -> call(() -> paymentService.handleCallback(paid, sign(paid)))));

        assertThat(outcomes).containsOnly("ok");
        assertThat(paymentStatus(o)).isEqualTo("PAID");
        // каждый из двух подзаказов ушёл на кухню ровно один раз
        assertThat(jdbc.queryForObject("SELECT count(*) FROM status_history WHERE venue_order_id IS NOT NULL "
                + "AND from_status = 'AWAITING_PAYMENT' AND to_status = 'NEW'", Integer.class)).isEqualTo(2);
    }

    // ───────────── автоотмена ─────────────

    @Test
    void unpaidOnlineOrderIsCancelledAfterTimeoutFromSettings() throws Exception {
        Online old = createOnline();
        Online fresh = createOnline();
        makeOld(old, 16);

        paymentService.expireUnpaidOrders();
        paymentService.expireUnpaidOrders();

        mvc.perform(get("/api/orders/{token}", old.token))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.paymentStatus").value("UNPAID"))
                .andExpect(jsonPath("$.venueOrders[*].status", everyItem(is("CANCELLED"))));
        assertThat(paymentStatus(old)).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForList("SELECT DISTINCT cancel_reason FROM venue_order WHERE order_id = ?",
                String.class, old.orderId)).containsExactly("Не оплачен вовремя");
        assertThat(paymentStatus(fresh)).isEqualTo("PENDING");
    }

    @Test
    void timeoutComesFromSettingTable() throws Exception {
        Online o = createOnline();
        makeOld(o, 16);
        jdbc.update("UPDATE setting SET value = 'PT30M' WHERE key = 'payment.online.timeout'");
        try {
            paymentService.expireUnpaidOrders();
            assertThat(paymentStatus(o)).isEqualTo("PENDING");
        } finally {
            jdbc.update("UPDATE setting SET value = 'PT15M' WHERE key = 'payment.online.timeout'");
        }
    }

    @Test
    void expiryDoesNotCancelPaidOrder() throws Exception {
        Online o = createOnline();
        mvc.perform(post("/bank/api/payments/{id}/confirm", o.bankId)).andExpect(status().isOk());
        makeOld(o, 16);

        paymentService.expireUnpaidOrders();

        mvc.perform(get("/api/orders/{token}", o.token))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.paymentStatus").value("PAID"));
    }

    /** Оплата и автоотмена в одну секунду: либо заказ оплачен и жив, либо отменён и деньги вернулись. */
    @Test
    void paymentAtTheSameMomentAsExpiryNeverLosesMoney() throws Exception {
        List<Online> orders = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Online o = createOnline();
            makeOld(o, 16);
            orders.add(o);
        }
        // гость уже нажал «Оплатить»: в банке PAID, callback ещё летит
        jdbc.update("UPDATE bank_payment SET status = 'PAID'");
        List<Callable<Object>> tasks = new ArrayList<>();
        tasks.add(() -> call(paymentService::expireUnpaidOrders));
        for (Online o : orders) {
            byte[] paid = callbackBody(o, "PAID", now());
            tasks.add(() -> call(() -> paymentService.handleCallback(paid, sign(paid))));
        }

        assertThat(runTogether(tasks)).containsOnly("ok");

        for (Online o : orders) {
            Map<String, Object> row = jdbc.queryForMap("""
                    SELECT o.status, o.payment_status, p.status AS payment, p.refunded_amount
                    FROM orders o JOIN payment p ON p.order_id = o.id WHERE o.id = ?""", o.orderId);
            if ("ACTIVE".equals(row.get("status"))) {
                assertThat(row).containsEntry("payment_status", "PAID").containsEntry("payment", "PAID");
            } else {
                assertThat(row).containsEntry("status", "CANCELLED").containsEntry("payment", "EXPIRED");
                assertThat((BigDecimal) row.get("refunded_amount")).isEqualByComparingTo("940.00");
            }
        }
    }

    @Test
    void lateBankPaymentAfterExpiryIsRefundedOnce() throws Exception {
        Online o = createOnline();
        makeOld(o, 16);
        paymentService.expireUnpaidOrders();

        mvc.perform(post("/bank/api/payments/{id}/confirm", o.bankId)).andExpect(status().isOk());
        byte[] again = callbackBody(o, "PAID", now());
        sendCallback(again, sign(again)).andExpect(status().isOk());

        assertThat(paymentStatus(o)).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT status FROM bank_payment", String.class)).isEqualTo("REFUNDED");
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM payment", BigDecimal.class))
                .isEqualByComparingTo("940.00");
        mvc.perform(get("/api/orders/{token}", o.token)).andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    // ───────────── возврат при отмене ─────────────

    @Test
    void guestCancelOfPaidOrderRefundsEverything() throws Exception {
        Online o = createOnline();
        mvc.perform(post("/bank/api/payments/{id}/confirm", o.bankId)).andExpect(status().isOk());

        mvc.perform(post("/api/orders/{token}/cancel", o.token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.paymentStatus").value("REFUNDED"));

        assertThat(paymentStatus(o)).isEqualTo("REFUNDED");
        assertThat(jdbc.queryForObject("SELECT status FROM bank_payment", String.class)).isEqualTo("REFUNDED");
        mvc.perform(get("/bank/api/payments/{id}", o.bankId)).andExpect(jsonPath("$.status").value("REFUNDED"));
    }

    @Test
    void kitchenCancelRefundsOnlyItsPartThenTheRest() throws Exception {
        Online o = createOnline();
        mvc.perform(post("/bank/api/payments/{id}/confirm", o.bankId)).andExpect(status().isOk());
        List<Long> venueOrders = jdbc.queryForList(
                "SELECT id FROM venue_order WHERE order_id = ? ORDER BY venue_id", Long.class, o.orderId);

        statusService.cancel(venueOrders.get(1), "Закончилось тесто", "15");

        assertThat(paymentStatus(o)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM payment", BigDecimal.class))
                .isEqualByComparingTo("590.00");
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM bank_payment", BigDecimal.class))
                .isEqualByComparingTo("590.00");

        statusService.cancel(venueOrders.get(0), "Закрываемся", "15");

        assertThat(paymentStatus(o)).isEqualTo("REFUNDED");
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM payment", BigDecimal.class))
                .isEqualByComparingTo("940.00");
        mvc.perform(get("/api/orders/{token}", o.token))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.paymentStatus").value("REFUNDED"));
    }

    @Test
    void partCancelledBeforePaymentIsRefundedRightAfterPayment() throws Exception {
        Online o = createOnline();
        Long pizza = jdbc.queryForObject("SELECT id FROM venue_order WHERE order_id = ? AND venue_id = 2", Long.class,
                o.orderId);
        statusService.cancel(pizza, "Нет теста", "15");

        mvc.perform(post("/bank/api/payments/{id}/confirm", o.bankId)).andExpect(status().isOk());

        assertThat(paymentStatus(o)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM bank_payment", BigDecimal.class))
                .isEqualByComparingTo("590.00");
        mvc.perform(get("/api/orders/{token}", o.token)).andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void guestCancelOfUnpaidOnlineOrderClosesPayment() throws Exception {
        Online o = createOnline();

        mvc.perform(post("/api/orders/{token}/cancel", o.token))
                .andExpect(jsonPath("$.paymentStatus").value("UNPAID"));

        assertThat(paymentStatus(o)).isEqualTo("EXPIRED");
    }

    // ───────────── депозит брони ─────────────

    @Test
    void depositPaymentForReservation() throws Exception {
        String body = "{\"reservationId\":42,\"amount\":\"6000.00\",\"reservationToken\":\"TTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTT\"}";
        mvc.perform(post("/internal/payments").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        String created = deposit(body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.amount").value("6000.00"))
                .andReturn().getResponse().getContentAsString();
        Integer id = JsonPath.read(created, "$.id");
        String bankId = JsonPath.read(created, "$.bankPaymentId");
        // повтор запроса core — тот же платёж (200), другая сумма по той же брони — 409
        deposit(body).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
        deposit("{\"reservationId\":42,\"amount\":\"7000.00\",\"reservationToken\":\"TTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTT\"}").andExpect(status().isConflict());
        mvc.perform(get("/api/payments/{id}", id).param("token", "x")).andExpect(status().isNotFound());
        refund(id).andExpect(status().isConflict());

        mvc.perform(post("/bank/api/payments/{id}/confirm", bankId)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM payment WHERE id = ?", String.class, id)).isEqualTo("PAID");

        String refunded = refund(id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"))
                .andReturn().getResponse().getContentAsString();
        // повтор возврата — тот же ответ, второго возврата в банке нет
        refund(id).andExpect(status().isOk()).andExpect(content().json(refunded, true));
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM bank_payment", BigDecimal.class))
                .isEqualByComparingTo("6000.00");
        mvc.perform(post("/internal/payments/{id}/refund", id)).andExpect(status().isForbidden());
    }

    @Test
    void depositPageOpensWithReservationTokenOnly() throws Exception {
        String token = "R".repeat(32);
        String created = deposit("{\"reservationId\":43,\"amount\":\"4000.00\",\"reservationToken\":\"" + token + "\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Integer id = JsonPath.read(created, "$.id");

        mvc.perform(get("/api/payments/{id}", id).param("token", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amount").value("4000.00"));
        mvc.perform(get("/api/payments/{id}", id).param("token", "R".repeat(31) + "X")).andExpect(status().isNotFound());
        mvc.perform(get("/api/payments/{id}", id)).andExpect(status().isNotFound());
        // токен брони не открывает платёж заказа, токен заказа — депозит
        Online o = createOnline();
        mvc.perform(get("/api/payments/{id}", o.paymentId).param("token", token)).andExpect(status().isNotFound());
        mvc.perform(get("/api/payments/{id}", id).param("token", o.token)).andExpect(status().isNotFound());

        // депозит до V8 без токена: повтор запроса core дописывает токен
        jdbc.update("UPDATE payment SET access_token = NULL WHERE id = ?", id);
        mvc.perform(get("/api/payments/{id}", id).param("token", token)).andExpect(status().isNotFound());
        deposit("{\"reservationId\":43,\"amount\":\"4000.00\",\"reservationToken\":\"" + token + "\"}")
                .andExpect(status().isOk());
        mvc.perform(get("/api/payments/{id}", id).param("token", token)).andExpect(status().isOk());
    }

    @Test
    void orderPaymentIsNotRefundedAsDeposit() throws Exception {
        Online o = createOnline();
        refund(o.paymentId).andExpect(status().isNotFound());
        deposit("{\"reservationId\":42,\"amount\":\"0\",\"reservationToken\":\"TTTTTTTTTTTTTTTTTTTTTTTTTTTTTTTT\"}").andExpect(status().isBadRequest());
        // без токена брони платёж не создаётся: гость не открыл бы страницу оплаты
        deposit("{\"reservationId\":42,\"amount\":\"6000.00\"}").andExpect(status().isBadRequest());
    }

    // ───────────── по ревью ─────────────

    @Test
    void shopAnswered409AndBankRetriesUntilPaid() throws Exception {
        Online o = createOnline();
        String realUrl = jdbc.queryForObject("SELECT callback_url FROM bank_payment", String.class);
        // магазин «отвечает» 409: callback уходит на confirm уже оплаченного платежа
        jdbc.update("UPDATE bank_payment SET callback_url = ?",
                "http://localhost:" + port + "/bank/api/payments/" + o.bankId + "/confirm");

        mvc.perform(post("/bank/api/payments/{id}/confirm", o.bankId)).andExpect(status().isOk());

        assertThat(paymentStatus(o)).isEqualTo("PENDING");
        assertThat(jdbc.queryForMap("SELECT callback_sent_at, callback_attempts FROM bank_payment"))
                .containsEntry("callback_sent_at", null).containsEntry("callback_attempts", 1);

        jdbc.update("UPDATE bank_payment SET callback_url = ?", realUrl);
        callbackSender.retryUndelivered();

        assertThat(paymentStatus(o)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT callback_sent_at IS NOT NULL FROM bank_payment", Boolean.class)).isTrue();
    }

    @Test
    void bankStopsRetryingAfterLimit() throws Exception {
        Online o = createOnline();
        jdbc.update("UPDATE bank_payment SET status = 'PAID', callback_attempts = 30, callback_url = ?",
                "http://localhost:" + port + "/bank/api/payments/" + o.bankId + "/confirm");

        callbackSender.retryUndelivered();

        assertThat(jdbc.queryForObject("SELECT callback_attempts FROM bank_payment", Integer.class)).isEqualTo(30);
    }

    @Test
    void failedBankRefundRollsBackCancellation() throws Exception {
        Online o = createOnline();
        mvc.perform(post("/bank/api/payments/{id}/confirm", o.bankId)).andExpect(status().isOk());
        // банк не может вернуть деньги
        jdbc.update("UPDATE bank_payment SET status = 'FAILED'");

        mvc.perform(post("/api/orders/{token}/cancel", o.token)).andExpect(status().isConflict());

        assertThat(jdbc.queryForList("SELECT status FROM venue_order WHERE order_id = ?", String.class, o.orderId))
                .containsOnly("NEW");
        assertThat(paymentStatus(o)).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM payment", BigDecimal.class))
                .isEqualByComparingTo("0");
        mvc.perform(get("/api/orders/{token}", o.token)).andExpect(jsonPath("$.paymentStatus").value("PAID"));
    }

    @Test
    void twoSimultaneousCancelsRefundOnce() throws Exception {
        Online o = createOnline();
        mvc.perform(post("/bank/api/payments/{id}/confirm", o.bankId)).andExpect(status().isOk());

        List<Object> outcomes = runTogether(List.of(
                () -> call(() -> orderService.cancelByGuest(o.token)),
                () -> call(() -> orderService.cancelByGuest(o.token))));

        assertThat(outcomes).filteredOn("ok"::equals).hasSize(1);
        assertThat(outcomes).filteredOn(ConflictException.class::isInstance).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM bank_payment", BigDecimal.class))
                .isEqualByComparingTo("940.00");
        assertThat(paymentStatus(o)).isEqualTo("REFUNDED");
    }

    @Test
    void callbackFromTheFutureIsRejected() throws Exception {
        Online o = createOnline();
        byte[] future = callbackBody(o, "PAID", now().plusMinutes(6));

        sendCallback(future, sign(future)).andExpect(status().isForbidden());
        assertThat(paymentStatus(o)).isEqualTo("PENDING");
    }

    @Test
    void signatureCaseDoesNotMatterButEmptyIsRejected() throws Exception {
        Online o = createOnline();
        byte[] paid = callbackBody(o, "PAID", now());

        sendCallback(paid, "").andExpect(status().isForbidden());
        sendCallback(paid, sign(paid).toUpperCase()).andExpect(status().isOk());
        assertThat(paymentStatus(o)).isEqualTo("PAID");
    }

    @Test
    void oversizedCallbackIsRejectedBeforeSignature() throws Exception {
        byte[] huge = new byte[8 * 1024 + 1];
        java.util.Arrays.fill(huge, (byte) 'a');

        sendCallback(huge, sign(huge)).andExpect(status().isPayloadTooLarge());
    }

    // ───────────── помощники ─────────────

    private record Online(long orderId, String token, int paymentId, String bankId) {
    }

    private Online createOnline() throws Exception {
        String body = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(CreateOrderApiTest.dineIn("ONLINE", "+9965557%05d".formatted(++phone))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        DocumentContext order = JsonPath.parse(body);
        int paymentId = order.read("$.paymentId");
        String bankId = jdbc.queryForObject("SELECT provider_ref FROM payment WHERE id = ?", String.class, paymentId);
        return new Online(((Integer) order.read("$.id")).longValue(), order.read("$.publicToken"), paymentId, bankId);
    }

    private byte[] callbackBody(Online o, String status, OffsetDateTime timestamp) {
        return ("{\"bankPaymentId\":\"" + o.bankId + "\",\"merchantRef\":\"" + o.paymentId
                + "\",\"amount\":\"940.00\",\"status\":\"" + status + "\",\"timestamp\":\"" + timestamp + "\"}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private static String sign(byte[] body) {
        return Hmac.sha256Hex(SECRET, body);
    }

    private ResultActions sendCallback(byte[] body, String signature) throws Exception {
        var request = post("/api/payments/callback").contentType(MediaType.APPLICATION_JSON).content(body);
        if (signature != null) {
            request.header("X-Bank-Signature", signature);
        }
        return mvc.perform(request);
    }

    private ResultActions deposit(String body) throws Exception {
        return mvc.perform(post("/internal/payments").header("X-Internal-Key", INTERNAL_KEY)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions refund(int paymentId) throws Exception {
        return mvc.perform(post("/internal/payments/{id}/refund", paymentId).header("X-Internal-Key", INTERNAL_KEY));
    }

    private String paymentStatus(Online o) {
        return jdbc.queryForObject("SELECT status FROM payment WHERE id = ?", String.class, o.paymentId);
    }

    private void makeOld(Online o, int minutes) {
        jdbc.update("UPDATE orders SET created_at = now() - make_interval(mins => ?) WHERE id = ?", minutes, o.orderId);
    }

    private int historyCount() {
        return jdbc.queryForObject("SELECT count(*) FROM status_history", Integer.class);
    }

    private static Object call(Runnable action) {
        try {
            action.run();
            return "ok";
        } catch (RuntimeException e) {
            return e;
        }
    }

    private static List<Object> runTogether(List<Callable<Object>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
