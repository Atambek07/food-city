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

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kg.foodcity.order.TestJwt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * R4b (ТЗ v1.0 §6.7): кассовая смена. Кассир 51 без смены из OrderApiTestBase. Заказ: плов 350 + пицца 590 = 940.
 * Ожидается = остаток + наличные кассира за смену + внесения − изъятия.
 */
class CashShiftApiTest extends OrderApiTestBase {

    private static final String CASHIER = TestJwt.access("51", "CASHIER", Map.of());
    private static final String WAITER = TestJwt.access("7", "WAITER", Map.of("hallId", 1L));

    @BeforeEach
    void coreAnswers() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), null));
    }

    @Test
    void openMoveCloseWithDiscrepancy() throws Exception {
        as(CASHIER, get("/api/cashier/shift")).andExpect(status().isOk()).andExpect(jsonPath("$.current").isEmpty());

        // без смены наличные не принимаются; карта — можно (в кассе денег не прибавляет)
        long first = order("+996555710001");
        as(CASHIER, markPaid(first, "CASH")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Откройте кассовую смену"));
        as(CASHIER, markPaid(first, "CARD")).andExpect(status().isOk());
        as(CASHIER, move("IN", "100", "размен")).andExpect(status().isConflict());

        as(CASHIER, json(post("/api/cashier/shift/open"), "{\"openingFloat\":-1}")).andExpect(status().isBadRequest());
        as(CASHIER, json(post("/api/cashier/shift/open"), "{\"openingFloat\":1000.555}"))
                .andExpect(status().isBadRequest());
        as(CASHIER, json(post("/api/cashier/shift/open"), "{\"openingFloat\":1000}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.openingFloat").value(1000.00)).andExpect(jsonPath("$.expected").value(1000.00))
                .andExpect(jsonPath("$.cardSales").value(0.00)).andExpect(jsonPath("$.counted").isEmpty());
        as(CASHIER, json(post("/api/cashier/shift/open"), "{\"openingFloat\":0}")).andExpect(status().isConflict());

        long second = order("+996555710002");
        as(CASHIER, markPaid(second, "CASH")).andExpect(status().isOk());
        as(CASHIER, move("IN", "200", "размен из сейфа")).andExpect(status().isOk());
        as(CASHIER, move("OUT", "100", "инкассация")).andExpect(status().isOk());
        as(CASHIER, move("OUT", "50", "  ")).andExpect(status().isBadRequest());
        as(CASHIER, move("OUT", "0", "ноль")).andExpect(status().isBadRequest());
        as(CASHIER, move("OUT", "99999", "больше, чем в кассе")).andExpect(status().isConflict());

        as(CASHIER, get("/api/cashier/shift")).andExpect(jsonPath("$.current.cashSales").value(940.00))
                .andExpect(jsonPath("$.current.cashIn").value(200.00))
                .andExpect(jsonPath("$.current.cashOut").value(100.00))
                .andExpect(jsonPath("$.current.expected").value(2040.00))
                .andExpect(jsonPath("$.current.movements[1].reason").value("инкассация"));

        as(CASHIER, json(post("/api/cashier/shift/close"), "{\"counted\":2000}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.expected").value(2040.00)).andExpect(jsonPath("$.counted").value(2000.00))
                .andExpect(jsonPath("$.discrepancy").value(-40.00)).andExpect(jsonPath("$.closedAt").isNotEmpty());
        as(CASHIER, json(post("/api/cashier/shift/close"), "{\"counted\":2000}")).andExpect(status().isConflict());
        as(CASHIER, markPaid(order("+996555710003"), "CASH")).andExpect(status().isConflict());

        as(CASHIER, get("/api/cashier/shift")).andExpect(jsonPath("$.current").isEmpty())
                .andExpect(jsonPath("$.recent[0].discrepancy").value(-40.00));
        assertThat(jdbc.queryForObject("SELECT details->>'discrepancy' FROM audit_log WHERE action = 'CASH_SHIFT_CLOSE'",
                String.class)).isEqualTo("-40.00");
    }

    @Test
    void onlyCashierHasCashShift() throws Exception {
        as(WAITER, get("/api/cashier/shift")).andExpect(status().isForbidden());
        mvc.perform(post("/api/cashier/shift/open")).andExpect(status().isUnauthorized());
    }

    private long order(String phone) throws Exception {
        String body = as(CASHIER, post("/api/cashier/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(CreateOrderApiTest.body("PICKUP", "CASH", phone, "")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Integer) JsonPath.read(body, "$.id")).longValue();
    }

    private static MockHttpServletRequestBuilder markPaid(long id, String method) {
        return json(post("/api/cashier/orders/{id}/mark-paid", id), "{\"method\":\"" + method + "\"}");
    }

    private static MockHttpServletRequestBuilder move(String type, String amount, String reason) {
        return json(post("/api/cashier/shift/movements"),
                "{\"type\":\"" + type + "\",\"amount\":" + amount + ",\"reason\":\"" + reason + "\"}");
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token));
    }
}
