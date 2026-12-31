package kg.foodcity.order.order;

import java.util.UUID;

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

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import kg.foodcity.order.TestJwt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Касса-оператор (ТЗ §4 CASHIER, §6.12, С7): поиск, заказ за гостя, оплата, возврат и отмена. Плов KESE 350 +
 * пицца Tez Tez 590 = 940 (CoreFixtures).
 */
class CashierApiTest extends OrderApiTestBase {

    private static final String CASHIER = TestJwt.access("50", "CASHIER", Map.of());
    private static final String KESE_COOK = TestJwt.access("15", "COOK", Map.of("venueId", 1L));
    private static final String TEZ_COOK = TestJwt.access("16", "COOK", Map.of("venueId", 2L));

    @Autowired
    OrderStatusService statusService;

    @BeforeEach
    void coreAnswers() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), null));
    }

    @Test
    void cashierCreatesPickupOrderThatGoesToKitchenUnpaid() throws Exception {
        cashier(createOrder("PICKUP", "CASH", "+996555700001"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.number").value("F-0001"))
                .andExpect(jsonPath("$.customerName").value("Айгуль"))
                .andExpect(jsonPath("$.phone").value("+996555700001"))
                .andExpect(jsonPath("$.paymentStatus").value("UNPAID"))
                .andExpect(jsonPath("$.venueOrders[0].status").value("NEW"));
        assertThat(jdbc.queryForObject("SELECT changed_by FROM status_history LIMIT 1", String.class)).isEqualTo("50");

        // лимит неоплаченных на телефон ⚠ cashier.unpaid_per_phone — тот же, что у гостя (AT-04a)
        cashier(createOrder("PICKUP", "CASH", "+996555700001")).andExpect(status().isConflict());
        cashier(createOrder("PICKUP", "ONLINE", "+996555700002")).andExpect(status().isBadRequest());
        cashier(post("/api/cashier/orders").header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cashierOrderCannotBeHandedOverBeforePayment() throws Exception {
        long id = id(cashier(createOrder("PICKUP", "CASH", "+996555700003")));
        long kese = venueOrderId(id, 1);
        statusService.accept(kese, 10, "15");
        statusService.markReady(kese, "15");

        mvc.perform(post("/api/kitchen/orders/{id}/handed", kese).header("Authorization", "Bearer " + KESE_COOK))
                .andExpect(status().isConflict());

        cashier(post("/api/cashier/orders/{id}/mark-paid", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("PAID"));
        mvc.perform(post("/api/kitchen/orders/{id}/handed", kese).header("Authorization", "Bearer " + KESE_COOK))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForMap("SELECT provider, method, paid_by FROM payment"))
                .containsEntry("provider", "CASH").containsEntry("method", "CASH").containsEntry("paid_by", "50");
    }

    @Test
    void searchByNumberPhoneAndActive() throws Exception {
        long first = id(cashier(createOrder("PICKUP", "CASH", "+996555700011")));
        long second = id(cashier(createOrder("PICKUP", "CASH", "+996555700012")));
        cashier(post("/api/cashier/orders/{id}/cancel", second).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"передумал\"}")).andExpect(status().isOk());

        cashier(get("/api/cashier/orders").param("q", "F-0001"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(first));
        cashier(get("/api/cashier/orders").param("q", "2"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(second));
        cashier(get("/api/cashier/orders").param("q", "0555700011"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].phone").value("+996555700011"));
        cashier(get("/api/cashier/orders").param("q", "+996 555 70 00 1"))
                .andExpect(jsonPath("$", hasSize(0)));
        cashier(get("/api/cashier/orders").param("q", "5557000"))
                .andExpect(jsonPath("$", hasSize(0)));
        cashier(get("/api/cashier/orders").param("q", "70001"))
                .andExpect(jsonPath("$", hasSize(0)));
        cashier(get("/api/cashier/orders"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(first));
        long third = id(cashier(createOrder("PICKUP", "CASH", "+996555700013")));
        cashier(markPaid(third, "CASH")).andExpect(status().isOk());
        // свежие сверху; id платежа в списке берётся одним запросом на все заказы
        cashier(get("/api/cashier/orders"))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(third))
                .andExpect(jsonPath("$[0].paymentId").isNumber())
                .andExpect(jsonPath("$[1].id").value(first))
                .andExpect(jsonPath("$[1].paymentId").value(org.hamcrest.Matchers.nullValue()));
        cashier(get("/api/cashier/orders").param("q", "x".repeat(21))).andExpect(status().isBadRequest());
    }

    @Test
    void markPaidWithCardAndRepeatIsIdempotent() throws Exception {
        long id = id(cashier(createOrder("PICKUP", "CASH", "+996555700021")));

        cashier(markPaid(id, "CARD")).andExpect(status().isOk());
        cashier(markPaid(id, "CARD")).andExpect(status().isOk());
        cashier(post("/api/cashier/orders/{id}/mark-paid", id)).andExpect(status().isConflict());
        cashier(markPaid(999, "CASH")).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT method FROM payment", String.class)).isEqualTo("CARD");
    }

    @Test
    void refundReturnsEverythingButNeverMoreThanPaid() throws Exception {
        long id = id(cashier(createOrder("PICKUP", "CASH", "+996555700031")));
        cashier(markPaid(id, "CASH")).andExpect(status().isOk());

        cashier(post("/api/cashier/orders/{id}/refund", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.paymentStatus").value("REFUNDED"));
        Map<String, Object> payment = jdbc.queryForMap("SELECT status, amount, refunded_amount FROM payment");
        assertThat(payment).containsEntry("status", "REFUNDED");
        assertThat((BigDecimal) payment.get("refunded_amount")).isEqualByComparingTo((BigDecimal) payment.get("amount"));
        assertThat(jdbc.queryForObject("SELECT cancel_reason FROM venue_order LIMIT 1", String.class))
                .isEqualTo("Возврат на кассе");

        cashier(post("/api/cashier/orders/{id}/refund", id)).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM payment", BigDecimal.class))
                .isEqualByComparingTo("940.00");
    }

    @Test
    void partialRefundReturnsOnlyNotHandedPart() throws Exception {
        long id = id(cashier(createOrder("PICKUP", "CASH", "+996555700041")));
        cashier(markPaid(id, "CASH")).andExpect(status().isOk());
        long kese = venueOrderId(id, 1);
        statusService.accept(kese, 10, "15");
        statusService.markReady(kese, "15");
        statusService.handOver(kese, "15");

        cashier(post("/api/cashier/orders/{id}/refund", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"пицца остыла\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("PAID"))
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertThat(jdbc.queryForMap("SELECT status, refunded_amount FROM payment"))
                .containsEntry("status", "PAID")
                .containsEntry("refunded_amount", new BigDecimal("590.00"));
        // всё выдано или отменено — возвращать больше нечего
        cashier(post("/api/cashier/orders/{id}/refund", id)).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT refunded_amount FROM payment", BigDecimal.class))
                .isEqualByComparingTo("590.00");
    }

    @Test
    void refundOnlyForPaidAndCancelOnlyForUnpaid() throws Exception {
        long id = id(cashier(createOrder("PICKUP", "CASH", "+996555700051")));

        cashier(post("/api/cashier/orders/{id}/refund", id)).andExpect(status().isConflict());
        cashier(post("/api/cashier/orders/{id}/cancel", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"\"}")).andExpect(status().isBadRequest());
        cashier(post("/api/cashier/orders/{id}/cancel", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"гость ушёл\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.paymentStatus").value("UNPAID"));
        cashier(post("/api/cashier/orders/{id}/cancel", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"ещё раз\"}")).andExpect(status().isConflict());
        cashier(markPaid(id, "CASH")).andExpect(status().isConflict());

        long paid = id(cashier(createOrder("PICKUP", "CASH", "+996555700052")));
        cashier(markPaid(paid, "CASH")).andExpect(status().isOk());
        cashier(post("/api/cashier/orders/{id}/cancel", paid).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"передумал\"}")).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment WHERE status = 'PAID'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void refundOfOnlinePaidOrderGoesBackThroughBank() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), table(1)));
        long id = ((Integer) JsonPath.read(mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                        .content(CreateOrderApiTest.dineIn("ONLINE", "+996555700061")))
                .andReturn().getResponse().getContentAsString(), "$.id")).longValue();
        String bankId = jdbc.queryForObject("SELECT provider_ref FROM payment", String.class);
        mvc.perform(post("/bank/api/payments/{id}/confirm", bankId)).andExpect(status().isOk());

        cashier(post("/api/cashier/orders/{id}/refund", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("REFUNDED"));
        assertThat(jdbc.queryForObject("SELECT status FROM bank_payment", String.class)).isEqualTo("REFUNDED");
        mvc.perform(post("/api/kitchen/orders/{id}/accept", venueOrderId(id, 2))
                        .header("Authorization", "Bearer " + TEZ_COOK).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"etaMinutes\":10}"))
                .andExpect(status().isConflict());
    }

    // ───────────── помощники ─────────────

    @Test
    void adminOrderListFiltersPagesAndShowsPayment() throws Exception {
        long first = id(cashier(createOrder("PICKUP", "CASH", "+996555700021")));
        long second = id(cashier(createOrder("PICKUP", "CASH", "+996555700022")));
        cashier(markPaid(second, "CASH")).andExpect(status().isOk());
        String admin = "Bearer " + TestJwt.access("1", "ADMIN", Map.of());

        // свежие сверху, номер отформатирован, у оплаченного — id платежа, подзаказы обеих точек на месте
        mvc.perform(get("/api/admin/orders").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].id").value(second))
                .andExpect(jsonPath("$.items[0].number").value("F-0002"))
                .andExpect(jsonPath("$.items[0].paymentId").isNumber())
                .andExpect(jsonPath("$.items[0].venueOrders", hasSize(2)))
                .andExpect(jsonPath("$.items[1].paymentId").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(get("/api/admin/orders").param("phone", "700021").header("Authorization", admin))
                .andExpect(jsonPath("$.items", hasSize(1))).andExpect(jsonPath("$.items[0].id").value(first));
        mvc.perform(get("/api/admin/orders").param("size", "1").param("page", "1").header("Authorization", admin))
                .andExpect(jsonPath("$.items", hasSize(1))).andExpect(jsonPath("$.items[0].id").value(first))
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.totalPages").value(2));
        // менеджер точки 1 видит заказы своей точки, чужую — нет
        String manager = "Bearer " + TestJwt.access("9", "VENUE_MANAGER", Map.of("venueId", 1L));
        mvc.perform(get("/api/admin/orders").param("venueId", "1").header("Authorization", manager))
                .andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get("/api/admin/orders").param("venueId", "2").header("Authorization", manager))
                .andExpect(status().isForbidden());
    }

    private ResultActions cashier(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + CASHIER));
    }

    private static MockHttpServletRequestBuilder createOrder(String type, String payment, String phone) {
        return post("/api/cashier/orders").header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content(CreateOrderApiTest.body(type, payment, phone, ""));
    }

    private static MockHttpServletRequestBuilder markPaid(long id, String method) {
        return post("/api/cashier/orders/{id}/mark-paid", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"" + method + "\"}");
    }

    private static long id(ResultActions created) throws Exception {
        return ((Integer) JsonPath.read(created.andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString(), "$.id")).longValue();
    }

    private long venueOrderId(long orderId, long venueId) {
        return jdbc.queryForObject("SELECT id FROM venue_order WHERE order_id = ? AND venue_id = ?", Long.class,
                orderId, venueId);
    }
}
