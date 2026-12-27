package kg.foodcity.order.order;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.order.client.CoreClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * R1 (ТЗ v1.0 §6.3, §9.6): обслуживание стола. Официант 7 зала 1 на смене (OrderApiTestBase), стол 1-07 зала 1.
 */
class VisitApiTest extends OrderApiTestBase {

    private static final String WAITER = TestJwt.access("7", "WAITER", Map.of("hallId", 1L));
    private static final String OFF_SHIFT = TestJwt.access("77", "WAITER", Map.of("hallId", 1L));
    private static final String OTHER_HALL = TestJwt.access("60", "WAITER", Map.of("hallId", 2L));
    private static final String CASHIER = TestJwt.access("21", "CASHIER", Map.of());
    private static final String OPEN = "{\"tableQrToken\":\"qr-1-07\",\"guests\":3}";

    @BeforeEach
    void table107() {
        when(coreClient.table(any())).thenReturn(new CoreClient.TablePublic(7L, "1-07", 4, new CoreClient.HallRef(1L)));
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), table(1)));
    }

    @Test
    void fullServiceCycleFromOpenToFreeTable() throws Exception {
        long id = idOf(as(WAITER, post("/api/visits").contentType(MediaType.APPLICATION_JSON).content(OPEN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.visit.status").value("OPEN"))
                .andExpect(jsonPath("$.visit.guests").value(3))
                .andExpect(jsonPath("$.visit.mine").value(true)), "$.visit.id");

        // стол занят: второе открытие — 409
        as(WAITER, post("/api/visits").contentType(MediaType.APPLICATION_JSON).content(OPEN)).andExpect(status().isConflict());

        waiterOrder().andExpect(status().isCreated());
        as(WAITER, get("/api/visits/{id}", id))
                .andExpect(jsonPath("$.visit.status").value("SERVING"))
                .andExpect(jsonPath("$.visit.ordersCount").value(1))
                .andExpect(jsonPath("$.visit.amountDue").value("350.00"))
                .andExpect(jsonPath("$.byVenue[0].amount").value("350.00"));

        as(WAITER, post("/api/visits/{id}/request-bill", id)).andExpect(jsonPath("$.visit.status").value("BILL_REQUESTED"));
        // дозаказ после запроса счёта: счёт снова открыт
        waiterOrder().andExpect(status().isCreated());
        as(WAITER, get("/api/visits")).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("SERVING"))
                .andExpect(jsonPath("$[0].amountDue").value("700.00"));

        // не оплачено — освободить нельзя
        as(WAITER, post("/api/visits/{id}/release", id)).andExpect(status().isConflict());

        as(WAITER, post("/api/visits/{id}/pay", id).contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"CARD\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visit.status").value("PAID"))
                .andExpect(jsonPath("$.visit.amountDue").value("0.00"))
                .andExpect(jsonPath("$.orders[*].paymentStatus", hasSize(2)));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment WHERE status = 'PAID' AND method = 'CARD'",
                Integer.class)).isEqualTo(2);
        as(WAITER, post("/api/visits/{id}/pay", id)).andExpect(status().isConflict());

        as(WAITER, post("/api/visits/{id}/release", id)).andExpect(jsonPath("$.visit.status").value("CLEANING"));
        // убирают — новый заказ на этот стол не принимается
        waiterOrder().andExpect(status().isConflict());
        as(WAITER, post("/api/visits/{id}/cleaned", id)).andExpect(jsonPath("$.visit.status").value("CLOSED"));

        as(WAITER, get("/api/visits")).andExpect(jsonPath("$", hasSize(0)));
        as(WAITER, post("/api/visits").contentType(MediaType.APPLICATION_JSON).content(OPEN)).andExpect(status().isCreated());
    }

    @Test
    void waiterOrderOnFreeTableOpensVisitAndCashierOrderDoesNot() throws Exception {
        waiterOrder().andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM table_visit WHERE status = 'SERVING' AND waiter_id = 7",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders WHERE visit_id IS NOT NULL", Integer.class)).isEqualTo(1);

        jdbc.update("UPDATE table_visit SET status = 'CLOSED', closed_at = now()");
        as(CASHIER, post("/api/cashier/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(CreateOrderApiTest.dineIn("CASH", "+996555300001"))).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders WHERE visit_id IS NULL", Integer.class)).isEqualTo(1);
    }

    @Test
    void onlyWaiterOnShiftOfSameHallWorksWithTable() throws Exception {
        as(OFF_SHIFT, post("/api/visits").contentType(MediaType.APPLICATION_JSON).content(OPEN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Сначала начните смену"));
        // официант без смены не открывает стол и заказом
        mvc.perform(post("/api/orders").header("Authorization", "Bearer " + OFF_SHIFT)
                        .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                        .content(CreateOrderApiTest.dineIn("CASH", "+996555300002")))
                .andExpect(status().isConflict());

        long id = idOf(as(WAITER, post("/api/visits").contentType(MediaType.APPLICATION_JSON).content(OPEN)), "$.visit.id");
        as(OTHER_HALL, get("/api/visits/{id}", id)).andExpect(status().isForbidden());
        as(CASHIER, get("/api/visits")).andExpect(status().isForbidden());
        as(WAITER, post("/api/visits").contentType(MediaType.APPLICATION_JSON).content("{\"tableQrToken\":\"\",\"guests\":0}"))
                .andExpect(status().isBadRequest());

        // стол без заказов: «гости ушли» сразу освобождает
        as(WAITER, post("/api/visits/{id}/release", id)).andExpect(jsonPath("$.visit.status").value("CLOSED"));
    }

    @Test
    void shiftCannotEndWithOpenTable() throws Exception {
        long id = idOf(as(WAITER, post("/api/visits").contentType(MediaType.APPLICATION_JSON).content(OPEN)), "$.visit.id");
        as(WAITER, post("/api/staff/shifts/end")).andExpect(status().isConflict());
        as(WAITER, post("/api/visits/{id}/release", id)).andExpect(status().isOk());
        as(WAITER, post("/api/staff/shifts/end")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
        // смена закончена — стол не открыть
        as(WAITER, post("/api/visits").contentType(MediaType.APPLICATION_JSON).content(OPEN)).andExpect(status().isConflict());
    }

    /** R2: пересадка за свободный стол и объединение столов в один счёт; стол-источник освобождается. */
    @Test
    void moveToFreeTableAndMergeTablesIntoOneBill() throws Exception {
        when(coreClient.table("qr-1-08")).thenReturn(new CoreClient.TablePublic(8L, "1-08", 4, new CoreClient.HallRef(1L)));
        long a = idOf(as(WAITER, post("/api/visits").contentType(MediaType.APPLICATION_JSON).content(OPEN)), "$.visit.id");
        waiterOrder().andExpect(status().isCreated());
        waiterOrder().andExpect(status().isCreated());

        as(WAITER, move(a, "qr-1-08")).andExpect(status().isOk())
                .andExpect(jsonPath("$.visit.tableNumber").value("1-08"))
                .andExpect(jsonPath("$.visit.amountDue").value("700.00"));
        assertThat(jdbc.queryForList("SELECT DISTINCT table_number FROM orders", String.class)).containsExactly("1-08");
        as(WAITER, move(a, "qr-1-08")).andExpect(status().isConflict());
        as(OTHER_HALL, move(a, "qr-1-07")).andExpect(status().isForbidden());

        // стол 1-07 свободен: новые гости, пересадить их на занятый 1-08 нельзя
        long b = idOf(as(WAITER, post("/api/visits").contentType(MediaType.APPLICATION_JSON)
                .content("{\"tableQrToken\":\"qr-1-07\",\"guests\":2}")), "$.visit.id");
        as(WAITER, move(b, "qr-1-08")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Стол 1-08 занят: объедините столы"));

        as(WAITER, post("/api/visits/{id}/pay", a).contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"CARD\"}"))
                .andExpect(jsonPath("$.visit.status").value("PAID"));
        waiterOrder().andExpect(status().isCreated());

        as(WAITER, merge(a, b)).andExpect(status().isOk())
                .andExpect(jsonPath("$.visit.status").value("SERVING"))
                .andExpect(jsonPath("$.visit.guests").value(5))
                .andExpect(jsonPath("$.visit.ordersCount").value(3))
                .andExpect(jsonPath("$.visit.amountDue").value("350.00"));
        assertThat(jdbc.queryForObject("SELECT status FROM table_visit WHERE id = ?", String.class, b)).isEqualTo("CLOSED");
        assertThat(jdbc.queryForList("SELECT DISTINCT table_number FROM orders", String.class)).containsExactly("1-08");
        as(WAITER, merge(a, b)).andExpect(status().isConflict());
        as(WAITER, merge(a, a)).andExpect(status().isBadRequest());
        as(WAITER, get("/api/visits")).andExpect(jsonPath("$", hasSize(1)));
        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE action IN ('VISIT_MOVE', 'VISIT_MERGE') ORDER BY id",
                String.class)).containsExactly("VISIT_MOVE", "VISIT_MERGE");
    }

    private static MockHttpServletRequestBuilder move(long visitId, String token) {
        return post("/api/visits/{id}/move", visitId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"tableQrToken\":\"" + token + "\"}");
    }

    private static MockHttpServletRequestBuilder merge(long visitId, long sourceId) {
        return post("/api/visits/{id}/merge", visitId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sourceVisitId\":" + sourceId + "}");
    }

    @Test
    void partialAndCombinedPaymentWithChangeAndRefundOfSeveralPayments() throws Exception {
        waiterOrder().andExpect(status().isCreated());
        waiterOrder().andExpect(status().isCreated());
        long visitId = jdbc.queryForObject("SELECT id FROM table_visit", Long.class);

        // часть картой: 300 из 700
        pay(visitId, "k1", "{\"method\":\"CARD\",\"amount\":300}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(300.0))
                .andExpect(jsonPath("$.detail.visit.amountDue").value("400.00"))
                .andExpect(jsonPath("$.detail.visit.status").value("SERVING"));
        // повтор того же запроса ничего не списывает
        pay(visitId, "k1", "{\"method\":\"CARD\",\"amount\":300}")
                .andExpect(jsonPath("$.accepted").value(0.0))
                .andExpect(jsonPath("$.detail.visit.amountDue").value("400.00"));
        // больше остатка, без ключа, «получено» меньше суммы — 400
        pay(visitId, "k2", "{\"method\":\"CASH\",\"amount\":401}").andExpect(status().isBadRequest());
        as(WAITER, post("/api/visits/{id}/payments", visitId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"CASH\"}")).andExpect(status().isBadRequest());
        pay(visitId, "k3", "{\"method\":\"CASH\",\"amount\":400,\"received\":300}").andExpect(status().isBadRequest());

        // остаток наличными с 500 → сдача 100, стол оплачен
        pay(visitId, "k4", "{\"method\":\"CASH\",\"received\":500}")
                .andExpect(jsonPath("$.accepted").value(400.0))
                .andExpect(jsonPath("$.change").value(100.0))
                .andExpect(jsonPath("$.detail.visit.status").value("PAID"))
                .andExpect(jsonPath("$.detail.visit.amountDue").value("0.00"));
        assertThat(jdbc.queryForList("SELECT method || ':' || amount FROM payment ORDER BY id", String.class))
                .containsExactly("CARD:300.00", "CASH:50.00", "CASH:350.00");

        // отмена первого заказа (два платежа) возвращает оба, второй заказ не трогает
        long firstVenueOrder = jdbc.queryForObject("SELECT min(id) FROM venue_order", Long.class);
        String cook = TestJwt.access("31", "COOK", Map.of("venueId", 1L));
        as(cook, post("/api/kitchen/orders/{id}/cancel", firstVenueOrder).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"ошибка\"}")).andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT refunded_amount FROM payment ORDER BY id", String.class))
                .containsExactly("300.00", "50.00", "0.00");
    }

    private ResultActions pay(long visitId, String key, String body) throws Exception {
        return as(WAITER, post("/api/visits/{id}/payments", visitId).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void courseWaitsUntilWaiterFiresIt() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), table(1)));
        String items = "[{\"dishId\":101,\"qty\":1,\"course\":2},{\"dishId\":201,\"qty\":1}]";
        String body = CreateOrderApiTest.body("DINE_IN", "CASH", "+996555300100",
                ",\"tableQrToken\":\"" + CoreFixtures.TABLE_TOKEN + "\"", items);
        String created = as(WAITER, post("/api/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        // плов (курс 2) ждёт, пицца (курс 0) сразу на кухне
        assertThat(jdbc.queryForList("SELECT status || ':' || course FROM venue_order ORDER BY id", String.class))
                .containsExactly("HELD:2", "NEW:0");
        long visitId = jdbc.queryForObject("SELECT visit_id FROM orders", Long.class);
        String kese = TestJwt.access("31", "COOK", Map.of("venueId", 1L));
        as(kese, get("/api/kitchen/orders")).andExpect(jsonPath("$", hasSize(0)));

        as(WAITER, post("/api/visits/{id}/fire", visitId).contentType(MediaType.APPLICATION_JSON).content("{\"course\":1}"))
                .andExpect(status().isConflict());
        as(WAITER, post("/api/visits/{id}/fire", visitId).contentType(MediaType.APPLICATION_JSON).content("{\"course\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders[0].venueOrders[0].status").value("NEW"))
                .andExpect(jsonPath("$.orders[0].venueOrders[0].course").value(2));
        as(kese, get("/api/kitchen/orders")).andExpect(jsonPath("$", hasSize(1)));
        as(WAITER, post("/api/visits/{id}/fire", visitId).contentType(MediaType.APPLICATION_JSON).content("{\"course\":2}"))
                .andExpect(status().isConflict());
        assertThat(created).contains("\"course\":2");

        // курсы — только у официанта за столом: кассир и «с собой» → 400
        as(CASHIER, post("/api/cashier/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CreateOrderApiTest.body("PICKUP", "CASH", "+996555300101", "", items)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void twoWaitersOpeningSameTableAtOnceGetOneVisit() throws Exception {
        jdbc.update("INSERT INTO staff_shift (user_id, role, hall_id, status, started_at) VALUES (8, 'WAITER', 1, 'ON_SHIFT', now())");
        String second = TestJwt.access("8", "WAITER", Map.of("hallId", 1L));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (String token : List.of(WAITER, second)) {
                Callable<Integer> open = () -> as(token, post("/api/visits").contentType(MediaType.APPLICATION_JSON)
                        .content(OPEN)).andReturn().getResponse().getStatus();
                results.add(pool.submit(open));
            }
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> f : results) {
                codes.add(f.get());
            }
            assertThat(codes).containsExactlyInAnyOrder(201, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM table_visit", Integer.class)).isEqualTo(1);
    }

    private int phone = 300010;

    // у каждого заказа свой телефон: лимит «неоплаченных на телефон» проверяет OrderConcurrencyTest, не этот тест
    private ResultActions waiterOrder() throws Exception {
        return as(WAITER, post("/api/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(CreateOrderApiTest.dineIn("CASH", "+996555" + phone++)));
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private static long idOf(ResultActions result, String path) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), path)).longValue();
    }
}
