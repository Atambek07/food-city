package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.TABLE_TOKEN;
import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import java.util.concurrent.atomic.AtomicInteger;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.security.Hmac;
import kg.foodcity.order.order.dto.CartItem;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.OrderResponse;
import kg.foodcity.order.payment.Payment;
import kg.foodcity.order.payment.PaymentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Телефон официанта (ТЗ §4, С6а): только свой зал, «Подано», счёт стола по точкам, «Оплачено» через CashProvider.
 * Залы как в CoreFixtures.table(floor): hallId = этаж, стол {@code <этаж>-07}. KESE — точка 1 (плов 350),
 * Tez Tez — точка 2 (пицца 590).
 */
class WaiterApiTest extends OrderApiTestBase {

    private static final AtomicInteger PHONES = new AtomicInteger();
    private static final byte[] BANK_SECRET =
            "test-only-bank-hmac-secret-at-least-32-chars".getBytes(StandardCharsets.UTF_8);

    @Autowired
    OrderService orderService;

    @Autowired
    OrderStatusService statusService;

    @Autowired
    PaymentService paymentService;

    @Autowired
    Clock clock;

    @Test
    void waiterOfFirstFloorDoesNotSeeOrTouchThirdFloor() throws Exception {
        OrderResponse first = create(1, PaymentMethod.CASH);
        OrderResponse third = create(3, PaymentMethod.CASH);
        readyAll(first);
        readyAll(third);
        long thirdKese = third.venueOrders().get(0).id();

        waiter(get("/api/waiter/ready"), 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].tableNumber").value("1-07"))
                .andExpect(jsonPath("$[1].tableNumber").value("1-07"));
        waiter(get("/api/waiter/ready").param("hall", "3"), 1).andExpect(status().isForbidden());
        waiter(post("/api/waiter/venue-orders/{id}/served", thirdKese), 1).andExpect(status().isForbidden());
        waiter(get("/api/waiter/tables/3-07/bill"), 1).andExpect(status().isForbidden());
        waiter(markPaid(third.id(), "CASH"), 1).andExpect(status().isForbidden());
        waiter(get("/api/waiter/ready"), 3).andExpect(jsonPath("$", hasSize(2)));

        assertThat(jdbc.queryForObject("SELECT status FROM venue_order WHERE id = ?", String.class, thirdKese))
                .isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment", Integer.class)).isZero();
        // заказ за гостя у стола чужого зала тоже нельзя
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), table(3)));
        mvc.perform(post("/api/orders").header("Authorization", "Bearer " + waiterJwt(1))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CreateOrderApiTest.dineIn("CASH", nextPhone())))
                .andExpect(status().isForbidden());
    }

    /** R4b-2: официант несёт наличные в кассу — платёж ложится в открытую кассовую смену (единственную или выбранную). */
    @Test
    void waiterCashGoesToOpenRegister() throws Exception {
        OrderResponse first = create(1, PaymentMethod.CASH);
        waiter(markPaid(first.id(), "CASH"), 1).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT cash_shift_id FROM payment WHERE order_id = ?", Long.class, first.id()))
                .isEqualTo(1L);

        jdbc.update("INSERT INTO cash_shift (cashier_id, cashier_name, opened_at, opening_float) VALUES (51, 'Касса 2', now(), 0)");
        waiter(get("/api/staff/cash-registers"), 1).andExpect(status().isOk())
                .andExpect(jsonPath("$[1].id").value(2)).andExpect(jsonPath("$[1].cashierName").value("Касса 2"));
        OrderResponse second = create(1, PaymentMethod.CASH);
        waiter(markPaid(second.id(), "CASH"), 1).andExpect(status().isBadRequest());
        waiter(post("/api/waiter/orders/{id}/mark-paid", second.id()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"CASH\",\"cashShiftId\":2}"), 1).andExpect(status().isOk());
        mvc.perform(get("/api/cashier/shift").header("Authorization", "Bearer " + TestJwt.access("51", "CASHIER", Map.of())))
                .andExpect(jsonPath("$.current.cashSales").value(940.00))
                .andExpect(jsonPath("$.current.expected").value(940.00));

        jdbc.update("UPDATE cash_shift SET closed_at = now(), expected = 0, counted = 0");
        OrderResponse third = create(1, PaymentMethod.CASH);
        waiter(markPaid(third.id(), "CASH"), 1).andExpect(status().isConflict());
        waiter(markPaid(third.id(), "CARD"), 1).andExpect(status().isOk());
    }

    @Test
    void waiterWithoutHallAndUnknownIdsAreRejected() throws Exception {
        String noHall = TestJwt.access("7", "WAITER", Map.of());
        mvc.perform(get("/api/waiter/ready").header("Authorization", "Bearer " + noHall))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/waiter/tables/1-07/bill").header("Authorization", "Bearer " + noHall))
                .andExpect(status().isForbidden());
        waiter(post("/api/waiter/venue-orders/999/served"), 1).andExpect(status().isNotFound());
        waiter(markPaid(999, "CASH"), 1).andExpect(status().isNotFound());
        waiter(markPaid(999, "ONLINE"), 1).andExpect(status().isNotFound());
        waiter(post("/api/waiter/orders/1/mark-paid").contentType(MediaType.APPLICATION_JSON).content("{}"), 1)
                .andExpect(status().isBadRequest());
    }

    @Test
    void pickupByGuestIsNotInWaiterList() throws Exception {
        OrderResponse self = create(1, PaymentMethod.CASH, false);
        readyAll(self);

        waiter(get("/api/waiter/ready"), 1).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void servedThenBillSplitByVenueThenPaidAtTable() throws Exception {
        OrderResponse order = create(1, PaymentMethod.CASH);
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), table(1)));
        OrderResponse second = orderService.create(request(PaymentMethod.CASH, true), UUID.randomUUID().toString(),
                Lang.ru, staffJwt()).order();
        readyAll(order);

        for (var v : order.venueOrders()) {
            waiter(post("/api/waiter/venue-orders/{id}/served", v.id()), 1)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("HANDED_OVER"))
                    .andExpect(jsonPath("$.paymentStatus").value("UNPAID"));
        }
        waiter(get("/api/waiter/tables/1-07/bill"), 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tableNumber").value("1-07"))
                .andExpect(jsonPath("$.orders", hasSize(2)))
                .andExpect(jsonPath("$.orders[0].customerName").value("Айбек"))
                .andExpect(jsonPath("$.byVenue", hasSize(2)))
                .andExpect(jsonPath("$.byVenue[0].venueId").value(1))
                .andExpect(jsonPath("$.byVenue[0].venueName.ru").value("KESE Чайкана"))
                .andExpect(jsonPath("$.byVenue[0].amount").value("700.00"))
                .andExpect(jsonPath("$.byVenue[1].venueId").value(2))
                .andExpect(jsonPath("$.byVenue[1].amount").value("590.00"))
                .andExpect(jsonPath("$.total").value("1290.00"));

        waiter(markPaid(order.id(), "QR"), 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("PAID"))
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        Map<String, Object> payment = jdbc.queryForMap(
                "SELECT provider, method, status, amount, paid_by, paid_at FROM payment WHERE order_id = ?", order.id());
        assertThat(payment).containsEntry("provider", "CASH").containsEntry("method", "QR")
                .containsEntry("status", "PAID").containsEntry("paid_by", "7");
        assertThat((BigDecimal) payment.get("amount")).isEqualByComparingTo("940.00");
        assertThat(payment.get("paid_at")).isNotNull();
        // в счёте остался только второй заказ
        waiter(get("/api/waiter/tables/1-07/bill"), 1)
                .andExpect(jsonPath("$.orders", hasSize(1)))
                .andExpect(jsonPath("$.orders[0].id").value(second.id()))
                .andExpect(jsonPath("$.total").value("350.00"));
    }

    @Test
    void billSkipsCancelledVenueOrderAndPaymentTakesOnlyTheRest() throws Exception {
        OrderResponse order = create(1, PaymentMethod.CASH);
        statusService.cancel(order.venueOrders().get(1).id(), "нет теста", "15");

        waiter(get("/api/waiter/tables/1-07/bill"), 1)
                .andExpect(jsonPath("$.byVenue", hasSize(1)))
                .andExpect(jsonPath("$.total").value("350.00"));
        waiter(markPaid(order.id(), "CASH"), 1).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT amount FROM payment", BigDecimal.class)).isEqualByComparingTo("350.00");
        waiter(get("/api/waiter/tables/2-07/bill"), 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders", hasSize(0)))
                .andExpect(jsonPath("$.total").value("0.00"));
    }

    @Test
    void markPaidIsIdempotentAndOtherMethodIsConflict() throws Exception {
        OrderResponse order = create(1, PaymentMethod.CASH);

        waiter(markPaid(order.id(), "CASH"), 1).andExpect(status().isOk());
        int history = jdbc.queryForObject("SELECT count(*) FROM status_history", Integer.class);
        waiter(markPaid(order.id(), "CASH"), 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("PAID"));
        waiter(markPaid(order.id(), "CARD"), 1).andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM status_history", Integer.class)).isEqualTo(history);
    }

    @Test
    void parallelMarkPaidCreatesOnePayment() throws Exception {
        long orderId = create(1, PaymentMethod.CASH).id();
        List<Callable<Object>> tasks = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            tasks.add(() -> call(() -> paymentService.markPaidOnSite(orderId, Payment.Method.CASH, "7", 1L)));
        }

        assertThat(runTogether(tasks)).containsOnly("ok");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment WHERE order_id = ?", Integer.class, orderId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT payment_status FROM orders WHERE id = ?", String.class, orderId))
                .isEqualTo("PAID");
    }

    /**
     * Гость оплатил онлайн и одновременно отдал деньги официанту: кто первым взял блокировку заказа, тот и прав.
     * Онлайн первым — официант получает 409 и денег не берёт. Официант первым — онлайн-платёж закрыт, а деньги
     * банка сразу возвращаются. В обоих случаях заказ оплачен ровно один раз.
     */
    @Test
    void markPaidRacingOnlinePaymentNeverChargesTwice() throws Exception {
        List<long[]> orders = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            OrderResponse o = create(1, PaymentMethod.ONLINE);
            orders.add(new long[] {o.id(), o.paymentId()});
        }
        // гость уже нажал «Оплатить» в банке, callback ещё летит
        jdbc.update("UPDATE bank_payment SET status = 'PAID'");
        List<Callable<Object>> tasks = new ArrayList<>();
        for (long[] o : orders) {
            byte[] callback = callback(o[1]);
            tasks.add(() -> call(() -> paymentService.handleCallback(callback, Hmac.sha256Hex(BANK_SECRET, callback))));
            tasks.add(() -> call(() -> paymentService.markPaidOnSite(o[0], Payment.Method.CASH, "7", 1L)));
        }

        List<Object> results = runTogether(tasks);

        for (int i = 0; i < results.size(); i++) {
            Object r = results.get(i);
            if (i % 2 == 0) {
                assertThat(r).as("callback банка всегда принят").isEqualTo("ok");
            } else if (!"ok".equals(r)) {
                assertThat(r).isInstanceOf(ConflictException.class);
            }
        }
        for (long[] o : orders) {
            assertThat(jdbc.queryForObject("SELECT payment_status FROM orders WHERE id = ?", String.class, o[0]))
                    .isEqualTo("PAID");
            BigDecimal kept = jdbc.queryForObject("SELECT sum(amount - refunded_amount) FROM payment WHERE order_id = ?",
                    BigDecimal.class, o[0]);
            assertThat(kept).as("заказ оплачен ровно один раз").isEqualByComparingTo("940.00");
        }
    }

    @Test
    void cancelOfOrderPaidAtTableIsRefundedThroughPayment() throws Exception {
        OrderResponse order = create(1, PaymentMethod.CASH);
        waiter(markPaid(order.id(), "CARD"), 1).andExpect(status().isOk());

        statusService.cancel(order.venueOrders().get(1).id(), "сгорела", "15");
        assertThat(jdbc.queryForMap("SELECT status, refunded_amount FROM payment"))
                .containsEntry("status", "PAID")
                .containsEntry("refunded_amount", new BigDecimal("590.00"));
        assertThat(jdbc.queryForObject("SELECT payment_status FROM orders", String.class)).isEqualTo("PAID");

        statusService.cancel(order.venueOrders().get(0).id(), "гость ушёл", "15");
        assertThat(jdbc.queryForMap("SELECT status, refunded_amount FROM payment"))
                .containsEntry("status", "REFUNDED")
                .containsEntry("refunded_amount", new BigDecimal("940.00"));
        assertThat(jdbc.queryForObject("SELECT payment_status FROM orders", String.class)).isEqualTo("REFUNDED");
        waiter(markPaid(order.id(), "CASH"), 1).andExpect(status().isConflict());
    }

    // ───────────── помощники ─────────────

    private OrderResponse create(int floor, PaymentMethod method) {
        return create(floor, method, true);
    }

    private OrderResponse create(int floor, PaymentMethod method, boolean serveToTable) {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), table(floor)));
        return orderService.create(request(method, serveToTable), UUID.randomUUID().toString(), Lang.ru,
                staffJwt()).order();
    }

    private static CreateOrderRequest request(PaymentMethod method, boolean serveToTable) {
        return new CreateOrderRequest(OrderType.DINE_IN, TABLE_TOKEN, serveToTable, null, null,
                List.of(new CartItem(101L, 1, List.of(), null), new CartItem(201L, 1, List.of(), null)), null, null,
                "Айбек", nextPhone(), method, null, null, true);
    }

    /** Кассир (без лимита стола): за одним столом несколько неоплаченных заказов. */
    private static org.springframework.security.oauth2.jwt.Jwt staffJwt() {
        return org.springframework.security.oauth2.jwt.Jwt.withTokenValue("t").header("alg", "HS256")
                .subject("50").claim("role", "CASHIER").build();
    }

    private static String nextPhone() {
        return "+996555600" + String.format("%03d", PHONES.incrementAndGet());
    }

    private void readyAll(OrderResponse order) {
        order.venueOrders().forEach(v -> {
            statusService.accept(v.id(), 10, "15");
            statusService.markReady(v.id(), "15");
        });
    }

    private static String waiterJwt(long hall) {
        return TestJwt.access("7", "WAITER", Map.of("hallId", hall));
    }

    private ResultActions waiter(MockHttpServletRequestBuilder request, long hall) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + waiterJwt(hall)));
    }

    private static MockHttpServletRequestBuilder markPaid(long orderId, String method) {
        return post("/api/waiter/orders/{id}/mark-paid", orderId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"" + method + "\"}");
    }

    private byte[] callback(long paymentId) {
        String bankId = jdbc.queryForObject("SELECT provider_ref FROM payment WHERE id = ?", String.class, paymentId);
        return ("{\"bankPaymentId\":\"" + bankId + "\",\"merchantRef\":\"" + paymentId
                + "\",\"amount\":\"940.00\",\"status\":\"PAID\",\"timestamp\":\"" + OffsetDateTime.now(clock) + "\"}")
                .getBytes(StandardCharsets.UTF_8);
    }

    static Object call(Runnable action) {
        try {
            action.run();
            return "ok";
        } catch (RuntimeException e) {
            return e;
        }
    }

    static List<Object> runTogether(List<Callable<Object>> tasks) throws Exception {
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
