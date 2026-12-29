package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import kg.foodcity.order.TestJwt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class ExternalOrderApiTest extends OrderApiTestBase {
    private static final String CASHIER = "Bearer " + TestJwt.access("50", "CASHIER", Map.of());
    private static final String COOK = "Bearer " + TestJwt.access("15", "COOK", Map.of("venueId", 1L));

    @BeforeEach
    void setUp() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), null));
    }

    private MockHttpServletRequestBuilder external(String source, String ref) {
        return post("/api/cashier/external-orders").contentType(MediaType.APPLICATION_JSON).content("""
                {"source":"%s","externalRef":"%s","items":[{"dishId":101,"qty":1}]}
                """.formatted(source, ref));
    }

    @Test
    void paidPickupOnKitchenAndReportThenLocalRefund() throws Exception {
        jdbc.update("DELETE FROM cash_shift WHERE cashier_id = 50");
        mvc.perform(external("GLOVO", " 001 ").header("Authorization", CASHIER))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.externalRef").value("001"))
                .andExpect(jsonPath("$.source").value("GLOVO")).andExpect(jsonPath("$.type").value("PICKUP"))
                .andExpect(jsonPath("$.paymentMethod").value("AGGREGATOR"))
                .andExpect(jsonPath("$.paymentStatus").value("PAID"))
                .andExpect(jsonPath("$.venueOrders[0].status").value("NEW"));
        assertThat(jdbc.queryForMap("SELECT method, status, cash_shift_id, paid_by FROM payment"))
                .containsEntry("method", "AGGREGATOR").containsEntry("status", "PAID")
                .containsEntry("cash_shift_id", null).containsEntry("paid_by", "50");
        mvc.perform(get("/api/kitchen/orders").header("Authorization", COOK))
                .andExpect(jsonPath("$[0].source").value("GLOVO"))
                .andExpect(jsonPath("$[0].externalRef").value("001"));
        String day = jdbc.queryForObject("SELECT business_date::text FROM orders", String.class);
        mvc.perform(get("/api/admin/reports/revenue").param("from", day).param("to", day).param("groupBy", "source")
                        .header("Authorization", "Bearer " + TestJwt.access("1", "ADMIN", Map.of())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0][0]").value("GLOVO"))
                .andExpect(jsonPath("$.rows[0][2]").value("350.00"));
        mvc.perform(post("/api/cashier/orders/1/refund").header("Authorization", CASHIER))
                .andExpect(status().isOk()).andExpect(jsonPath("$.paymentStatus").value("REFUNDED"));
        assertThat(jdbc.queryForObject("SELECT status FROM payment", String.class)).isEqualTo("REFUNDED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_payment", Integer.class)).isZero();
    }

    @Test
    void ordinaryChannels() throws Exception {
        String items = "[{\"dishId\":101,\"qty\":3}]";
        mvc.perform(post("/api/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CreateOrderApiTest.body("DELIVERY", "CASH", "+996555700011", ",\"delivery\":{\"address\":\"Чуй 100\"}", items)))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/cashier/orders").header("Authorization", CASHIER)
                        .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                        .content(CreateOrderApiTest.body("PICKUP", "CASH", "+996555700012", "", items)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.source").value("STAFF"));
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), CoreFixtures.pizza(1), CoreFixtures.teaWithHoney(2)), CoreFixtures.table(1)));
        mvc.perform(post("/api/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CreateOrderApiTest.dineIn("CASH", "+996555700013")))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForList("SELECT source FROM orders ORDER BY id", String.class))
                .containsExactly("WEB", "STAFF", "QR");
    }

    @Test
    void handOverToAggregatorCourier() throws Exception {
        mvc.perform(external("YANDEX", "X").header("Authorization", CASHIER)).andExpect(status().isCreated());
        mvc.perform(post("/api/kitchen/orders/1/accept").header("Authorization", COOK)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"etaMinutes\":10}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/kitchen/orders/1/ready").header("Authorization", COOK)).andExpect(status().isOk());
        mvc.perform(post("/api/kitchen/orders/1/handed").header("Authorization", COOK))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("HANDED_OVER"));
    }

    @Test
    void uniqueWithinChannel() throws Exception {
        mvc.perform(external("GLOVO", "A").header("Authorization", CASHIER)).andExpect(status().isCreated());
        mvc.perform(external("GLOVO", " A ").header("Authorization", CASHIER)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Заказ Glovo №A уже зарегистрирован"));
        mvc.perform(external("YANDEX", "A").header("Authorization", CASHIER)).andExpect(status().isCreated());
    }

    @Test
    void concurrentDuplicate() throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(2);
        when(coreClient.quote(any())).thenAnswer(call -> {
            barrier.await(10, TimeUnit.SECONDS);
            return response(List.of(plov(0)), null);
        });
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<Integer> submit = () -> mvc.perform(external("YANDEX", "007").header("Authorization", CASHIER))
                    .andReturn().getResponse().getStatus();
            var results = executor.invokeAll(List.of(submit, submit));
            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(201, 409);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment", Integer.class)).isOne();
    }

    @Test
    void onlyCashierAndValidChannel() throws Exception {
        mvc.perform(external("GLOVO", "1")).andExpect(status().isUnauthorized());
        mvc.perform(external("GLOVO", "1").header("Authorization", COOK)).andExpect(status().isForbidden());
        mvc.perform(external("WEB", "1").header("Authorization", CASHIER)).andExpect(status().isBadRequest());
        mvc.perform(external("YANDEX", "  ").header("Authorization", CASHIER)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/orders").header("Authorization",
                        "Bearer " + TestJwt.access("7", "WAITER", Map.of("hallId", 1L)))
                        .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                        .content(CreateOrderApiTest.dineIn("AGGREGATOR", "+996555700001")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CreateOrderApiTest.body("PICKUP", "AGGREGATOR", "+996555700001", "")))
                .andExpect(status().isBadRequest());
    }
}
