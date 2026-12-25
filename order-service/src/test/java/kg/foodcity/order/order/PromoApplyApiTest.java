package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.order.order.dto.CartItem;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.promo.PromoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Промокод в quote и при оформлении (ТЗ §6.8, docs/db/order.md): каждое правило → ошибка поля promoCode,
 * атомарный общий лимит, лимит на телефон, возврат при отмене заказа.
 * Корзина: плов (точка 1, 350) + пицца (точка 2, 590) = 940.
 */
class PromoApplyApiTest extends OrderApiTestBase {

    private static final String ITEMS = "[{\"dishId\":101,\"qty\":1},{\"dishId\":201,\"qty\":1}]";

    @Autowired
    OrderService orderService;

    @Autowired
    PromoService promoService;

    @Autowired
    PlatformTransactionManager txManager;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE promo RESTART IDENTITY CASCADE");
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), null));
    }

    @Test
    void percentForWholeHallIgnoresCase() throws Exception {
        promo("TEN", "PERCENT", "10", "ALL", null);

        quote("PICKUP", "ten")
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andExpect(jsonPath("$.subtotal").value("940.00"))
                .andExpect(jsonPath("$.discount").value("94.00"))
                .andExpect(jsonPath("$.total").value("846.00"));
    }

    @Test
    void fixedIsCappedByBaseAndVenueScopeCountsOnlyItsVenue() throws Exception {
        promo("PIZZA", "PERCENT", "50", "VENUE", 2L);
        promo("BIGFIX", "FIXED", "5000", "ALL", null);
        promo("KFC", "FIXED", "100", "VENUE", 99L);

        quote("PICKUP", "PIZZA").andExpect(jsonPath("$.discount").value("295.00"))
                .andExpect(jsonPath("$.total").value("645.00"));
        quote("PICKUP", "BIGFIX").andExpect(jsonPath("$.discount").value("940.00"))
                .andExpect(jsonPath("$.total").value("0.00"));
        expectError(quote("PICKUP", "KFC"), "Промокод действует только на блюда другой точки");
    }

    @Test
    void deliveryScopeDiscountsOnlyDeliveryFee() throws Exception {
        promo("SHIP", "FIXED", "100", "DELIVERY", null);

        quote("DELIVERY", "SHIP")
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andExpect(jsonPath("$.deliveryFee").value("150.00"))
                .andExpect(jsonPath("$.discount").value("100.00"))
                .andExpect(jsonPath("$.total").value("990.00"));
        expectError(quote("PICKUP", "SHIP"), "Промокод действует только на доставку");
    }

    @Test
    void eachRuleIsFieldError() throws Exception {
        long off = promo("OFF", "FIXED", "50", "ALL", null);
        jdbc.update("UPDATE promo SET active = false WHERE id = ?", off);
        long soon = promo("SOON", "FIXED", "50", "ALL", null);
        jdbc.update("UPDATE promo SET starts_at = ? WHERE id = ?", OffsetDateTime.now().plusDays(1), soon);
        long old = promo("OLD", "FIXED", "50", "ALL", null);
        jdbc.update("UPDATE promo SET ends_at = ? WHERE id = ?", OffsetDateTime.now().minusMinutes(1), old);
        long gone = promo("GONE", "FIXED", "50", "ALL", null);
        jdbc.update("UPDATE promo SET usage_limit = 1, used_count = 1 WHERE id = ?", gone);
        long rich = promo("RICH", "FIXED", "50", "ALL", null);
        jdbc.update("UPDATE promo SET min_total = 1000 WHERE id = ?", rich);

        expectError(quote("PICKUP", "NOPE"), "Промокод не найден");
        expectError(quote("PICKUP", "OFF"), "Промокод не действует");
        expectError(quote("PICKUP", "SOON"), "Промокод ещё не действует");
        expectError(quote("PICKUP", "OLD"), "Срок действия промокода истёк");
        expectError(quote("PICKUP", "GONE"), "Промокоды закончились");
        expectError(quote("PICKUP", "RICH"), "Промокод действует для заказа от 1000.00 сом");
        // с ошибкой промокода заказ не создаётся
        create("OFF", "+996555300001").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("promoCode"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isZero();
    }

    @Test
    void orderSavesDiscountAndUsage() throws Exception {
        long id = promo("TEN", "PERCENT", "10", "ALL", null);

        create("ten", "+996555300002")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.discount").value("94.00"))
                .andExpect(jsonPath("$.total").value("846.00"))
                .andExpect(jsonPath("$.promoCode").value("TEN"));

        assertThat(jdbc.queryForObject("SELECT used_count FROM promo WHERE id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT phone FROM promo_usage WHERE promo_id = ?", String.class, id))
                .isEqualTo("+996555300002");
        assertThat(jdbc.queryForObject("SELECT amount FROM payment", java.math.BigDecimal.class))
                .isEqualByComparingTo("846.00");
    }

    @Test
    void perPhoneLimitAppliesOnOrder() throws Exception {
        long id = promo("ONCE", "FIXED", "50", "ALL", null);
        jdbc.update("UPDATE promo SET per_phone_limit = 1 WHERE id = ?", id);

        create("ONCE", "+996555300003").andExpect(status().isCreated());
        create("ONCE", "+996555300003").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("promoCode"))
                .andExpect(jsonPath("$.errors[0].message").value("Вы уже использовали этот промокод"));
        create("ONCE", "+996555300004").andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT used_count FROM promo WHERE id = ?", Integer.class, id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isEqualTo(2);
    }

    @Test
    void cancelledOrderReturnsUsage() throws Exception {
        long id = promo("BACK", "FIXED", "50", "ALL", null);
        jdbc.update("UPDATE promo SET usage_limit = 1 WHERE id = ?", id);
        String token = JsonPath.read(create("BACK", "+996555300005").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.publicToken");

        mvc.perform(post("/api/orders/{token}/cancel", token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.promoCode").value("BACK"));

        assertThat(jdbc.queryForObject("SELECT used_count FROM promo WHERE id = ?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM promo_usage", Integer.class)).isZero();
        create("BACK", "+996555300006").andExpect(status().isCreated());
    }

    @Test
    void parallelOrdersForLastSlotGiveOneOrder() throws Exception {
        long id = promo("LAST", "FIXED", "50", "ALL", null);
        jdbc.update("UPDATE promo SET usage_limit = 1 WHERE id = ?", id);
        int n = 6;

        List<Object> outcomes = runTogether(n, i -> {
            try {
                return orderService.create(request("LAST", "+99655540000" + i), UUID.randomUUID().toString(),
                        Lang.ru, null);
            } catch (BadRequestException e) {
                return e;
            }
        });

        assertThat(outcomes).filteredOn(OrderService.CreateResult.class::isInstance).hasSize(1);
        assertThat(outcomes).filteredOn(BadRequestException.class::isInstance).hasSize(n - 1)
                .allSatisfy(e -> assertThat(((BadRequestException) e).getErrors())
                        .extracting(FieldError::field).containsExactly("promoCode"));
        assertThat(jdbc.queryForObject("SELECT used_count FROM promo WHERE id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM promo_usage", Integer.class)).isEqualTo(1);
    }

    @Test
    void redeemRechecksPromoUnderLockAndFailedOrderRollsBackUsage() throws Exception {
        long id = promo("LIVE", "FIXED", "50", "ALL", null);
        long orderId = idOf(create("", "+996555300010").andExpect(status().isCreated()));
        TransactionTemplate tx = new TransactionTemplate(txManager);
        PromoService.Applied applied = new PromoService.Applied(id, "LIVE", new java.math.BigDecimal("50.00"));

        // заказ упал после списания — счётчик и использование откатываются вместе с ним
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            promoService.redeem(applied, orderId, "+996555300010");
            throw new IllegalStateException("падение после redeem");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT used_count FROM promo WHERE id = ?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM promo_usage", Integer.class)).isZero();

        // админ выключил промокод между quote и заказом / удалил его
        jdbc.update("UPDATE promo SET active = false WHERE id = ?", id);
        expectRejected(tx, applied, orderId, "Промокод не действует");
        jdbc.update("UPDATE promo SET active = true, ends_at = ? WHERE id = ?", OffsetDateTime.now().minusSeconds(1), id);
        expectRejected(tx, applied, orderId, "Срок действия промокода истёк");
        jdbc.update("DELETE FROM promo WHERE id = ?", id);
        expectRejected(tx, applied, orderId, "Промокод не найден");
    }

    @Test
    void replayWithSameIdempotencyKeyDoesNotRedeemTwice() throws Exception {
        long id = promo("TEN", "PERCENT", "10", "ALL", null);
        String key = UUID.randomUUID().toString();

        create("TEN", "+996555300011", key).andExpect(status().isCreated());
        create("TEN", "+996555300011", key).andExpect(status().isOk())
                .andExpect(jsonPath("$.discount").value("94.00"));

        assertThat(jdbc.queryForObject("SELECT used_count FROM promo WHERE id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM promo_usage", Integer.class)).isEqualTo(1);
    }

    @Test
    void parallelAndRepeatedCancelReturnUsageExactlyOnce() throws Exception {
        long id = promo("ONE", "FIXED", "50", "ALL", null);
        String body = create("ONE", "+996555300012").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.publicToken");
        long orderId = ((Number) JsonPath.read(body, "$.id")).longValue();
        // будто промокод использовали ещё 4 заказа: лишний декремент был бы виден
        jdbc.update("UPDATE promo SET used_count = 5 WHERE id = ?", id);

        runTogether(2, i -> mvc.perform(post("/api/orders/{token}/cancel", token)).andReturn());
        new TransactionTemplate(txManager).executeWithoutResult(s -> promoService.onVenueOrdersCancelled(
                new VenueOrdersCancelled(orderId, List.of())));

        assertThat(jdbc.queryForObject("SELECT used_count FROM promo WHERE id = ?", Integer.class, id)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM promo_usage", Integer.class)).isZero();
    }

    private void expectRejected(TransactionTemplate tx, PromoService.Applied applied, long orderId, String message) {
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> promoService.redeem(applied, orderId, "+996555300010")))
                .isInstanceOfSatisfying(BadRequestException.class, e -> assertThat(e.getErrors())
                        .containsExactly(new FieldError("promoCode", message)));
    }

    private static long idOf(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    private long promo(String code, String type, String value, String scope, Long venueId) {
        return jdbc.queryForObject("INSERT INTO promo (code, type, value, scope, venue_id) VALUES (?, ?, ?, ?, ?) "
                + "RETURNING id", Long.class, code, type, new java.math.BigDecimal(value), scope, venueId);
    }

    private ResultActions quote(String type, String promoCode) throws Exception {
        String extra = "DELIVERY".equals(type) ? ",\"delivery\":{\"address\":\"Чуй 100\"}" : "";
        return mvc.perform(post("/api/orders/quote").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"" + type + "\",\"items\":" + ITEMS + ",\"promoCode\":\"" + promoCode
                                + "\"" + extra + "}"))
                .andExpect(status().isOk());
    }

    private ResultActions create(String promoCode, String phone) throws Exception {
        return create(promoCode, phone, UUID.randomUUID().toString());
    }

    private ResultActions create(String promoCode, String phone, String key) throws Exception {
        return mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", key)
                .content("{\"type\":\"PICKUP\",\"items\":" + ITEMS + ",\"promoCode\":\"" + promoCode
                        + "\",\"customerName\":\"Айгуль\",\"phone\":\"" + phone
                        + "\",\"paymentMethod\":\"ONLINE\",\"consent\":true}"));
    }

    private static void expectError(ResultActions result, String message) throws Exception {
        result.andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("promoCode"))
                .andExpect(jsonPath("$.errors[0].message").value(message))
                .andExpect(jsonPath("$.discount").value("0.00"));
    }

    private static CreateOrderRequest request(String promoCode, String phone) {
        return new CreateOrderRequest(OrderType.PICKUP, null, null, null, null,
                List.of(new CartItem(101L, 1, List.of(), null), new CartItem(201L, 1, List.of(), null)),
                promoCode, null, "Айгуль", phone, PaymentMethod.ONLINE, null, null, true);
    }

    private interface Task<T> {
        T run(int i) throws Exception;
    }

    private static <T> List<T> runTogether(int n, Task<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int index = i;
                Callable<T> call = () -> {
                    start.await();
                    return task.run(index);
                };
                futures.add(pool.submit(call));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
