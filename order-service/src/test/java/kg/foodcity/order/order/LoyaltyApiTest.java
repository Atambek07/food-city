package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kg.foodcity.order.TestJwt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Баллы лояльности (ТЗ §6.9 [Э2], AT-14b-loyalty): только CUSTOMER; начисление 3 % после COMPLETED (от оплаченного
 * за блюда), 1 балл = 1 сом, оплата баллами до 30 % заказа, история операций, возврат при отмене.
 * Корзина: плов 350 + пицца 590 = 940 сом.
 */
class LoyaltyApiTest extends OrderApiTestBase {

    private static final long CUSTOMER_ID = 77;
    private static final String CUSTOMER = TestJwt.access("77", "CUSTOMER", Map.of());
    private static final String CART = "\"items\":[{\"dishId\":101,\"qty\":1},{\"dishId\":201,\"qty\":1}]";

    @Autowired
    OrderStatusService statusService;

    private int phones;

    @BeforeEach
    void coreAnswers() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), null));
    }

    @Test
    void completedOrderEarnsThreePercentOnce() throws Exception {
        long orderId = id(create(CUSTOMER, null).andExpect(status().isCreated()));
        complete(orderId);

        assertThat(balance()).isEqualByComparingTo("28.20");
        mvc.perform(get("/api/me/loyalty").header("Authorization", "Bearer " + CUSTOMER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value("28.20"))
                .andExpect(jsonPath("$.transactions[0].type").value("EARN"))
                .andExpect(jsonPath("$.transactions[0].amount").value("28.20"))
                .andExpect(jsonPath("$.transactions[0].orderId").value(orderId));
    }

    @Test
    void guestOrderEarnsNothing() throws Exception {
        long orderId = id(create(null, null).andExpect(status().isCreated()));
        complete(orderId);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM loyalty_tx", Integer.class)).isZero();
    }

    @Test
    void quoteChecksBalanceShareAndRole() throws Exception {
        give(500);
        quote(CUSTOMER, "50").andExpect(jsonPath("$.pointsUsed").value("50.00"))
                .andExpect(jsonPath("$.total").value("890.00"))
                .andExpect(jsonPath("$.errors.length()").value(0));
        quote(CUSTOMER, "300").andExpect(jsonPath("$.errors[0].field").value("pointsToUse"))
                .andExpect(jsonPath("$.errors[0].message").value("Баллами можно оплатить не больше 282.00 сом (30 %)"));
        quote(null, "10").andExpect(jsonPath("$.errors[0].field").value("pointsToUse"));
        jdbc.update("UPDATE loyalty_account SET balance = 20");
        quote(CUSTOMER, "50").andExpect(jsonPath("$.errors[0].message").value("На счёте только 20.00 баллов"));
    }

    @Test
    void spendOnOrderThenRefundOnCancel() throws Exception {
        give(100);
        long orderId = id(create(CUSTOMER, "50").andExpect(status().isCreated())
                .andExpect(jsonPath("$.pointsUsed").value("50.00"))
                .andExpect(jsonPath("$.total").value("890.00")));
        assertThat(balance()).isEqualByComparingTo("50.00");

        String token = jdbc.queryForObject("SELECT public_token FROM orders WHERE id = ?", String.class, orderId);
        mvc.perform(post("/api/orders/{t}/cancel", token)).andExpect(status().isOk());
        assertThat(balance()).as("баллы вернулись").isEqualByComparingTo("100.00");
        assertThat(jdbc.queryForList("SELECT type FROM loyalty_tx ORDER BY id", String.class))
                .containsExactly("SPEND", "REFUND");
    }

    @Test
    void pointsUsedReduceEarnBase() throws Exception {
        give(100);
        long orderId = id(create(CUSTOMER, "50").andExpect(status().isCreated()));
        complete(orderId);
        // 3 % от 890 (оплачено за блюда после баллов) = 26.70
        assertThat(balance()).isEqualByComparingTo("76.70");
    }

    @Test
    void notEnoughPointsAtCreateIs400AndNothingSpent() throws Exception {
        give(10);
        create(CUSTOMER, "50").andExpect(status().isBadRequest());
        assertThat(balance()).isEqualByComparingTo("10.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isZero();
    }

    private void give(int points) {
        jdbc.update("INSERT INTO loyalty_account (customer_id, balance) VALUES (?, ?)", CUSTOMER_ID, points);
    }

    private BigDecimal balance() {
        return jdbc.queryForObject("SELECT balance FROM loyalty_account WHERE customer_id = ?", BigDecimal.class,
                CUSTOMER_ID);
    }

    private ResultActions quote(String token, String points) throws Exception {
        var request = post("/api/orders/quote").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"PICKUP\"," + CART + ",\"pointsToUse\":" + points + "}");
        return mvc.perform(token == null ? request : request.header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    private ResultActions create(String token, String points) throws Exception {
        var request = post("/api/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"PICKUP\"," + CART + ",\"customerName\":\"Айгуль\",\"phone\":\"+99655590"
                        + String.format("%04d", ++phones) + "\",\"paymentMethod\":\"CASH\",\"consent\":true"
                        + (points == null ? "" : ",\"pointsToUse\":" + points) + "}");
        return mvc.perform(token == null ? request : request.header("Authorization", "Bearer " + token));
    }

    private static long id(ResultActions created) throws Exception {
        String json = created.andReturn().getResponse().getContentAsString();
        return Long.parseLong(json.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
    }

    /** Оплачен, обе точки приготовили и выдали → COMPLETED. */
    private void complete(long orderId) {
        statusService.markPaid(orderId, OrderStatusService.SYSTEM);
        for (Long venueOrderId : jdbc.queryForList("SELECT id FROM venue_order WHERE order_id = ? ORDER BY id",
                Long.class, orderId)) {
            statusService.accept(venueOrderId, 10, "15");
            statusService.markReady(venueOrderId, "15");
            statusService.handOver(venueOrderId, "15");
        }
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId))
                .isEqualTo("COMPLETED");
    }
}
