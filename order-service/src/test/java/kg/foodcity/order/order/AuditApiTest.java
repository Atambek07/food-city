package kg.foodcity.order.order;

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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kg.foodcity.order.TestJwt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** R0 (ТЗ v1.0 §6.9, §14): денежные действия сотрудников попадают в журнал, читает его только ADMIN. */
class AuditApiTest extends OrderApiTestBase {

    private static final String CASHIER = TestJwt.access("21", "CASHIER", Map.of());
    private static final String ADMIN = TestJwt.access("1", "ADMIN", Map.of());

    @BeforeEach
    void cleanAudit() {
        jdbc.execute("TRUNCATE audit_log");
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), table(1)));
    }

    @Test
    void onSitePaymentIsRecordedOnceAndCancelWithReason() throws Exception {
        long paid = create("+996555200001");
        cashier(post("/api/cashier/orders/{id}/mark-paid", paid).contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"CARD\"}")).andExpect(status().isOk());
        // повтор тем же способом идемпотентен — второй записи нет
        cashier(post("/api/cashier/orders/{id}/mark-paid", paid).contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"CARD\"}")).andExpect(status().isOk());

        long cancelled = create("+996555200002");
        cashier(post("/api/cashier/orders/{id}/cancel", cancelled).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Гость ушёл\"}")).andExpect(status().isOk());

        mvc.perform(get("/api/admin/audit").header("Authorization", "Bearer " + ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].action").value("ORDER_CANCEL"))
                .andExpect(jsonPath("$[0].details.reason").value("Гость ушёл"))
                .andExpect(jsonPath("$[1].action").value("PAYMENT_ON_SITE"))
                .andExpect(jsonPath("$[1].actorId").value("21"))
                .andExpect(jsonPath("$[1].entityId").value(String.valueOf(paid)))
                .andExpect(jsonPath("$[1].details.method").value("CARD"));

        mvc.perform(get("/api/admin/audit").param("entity", "order").param("entityId", String.valueOf(cancelled))
                        .header("Authorization", "Bearer " + ADMIN))
                .andExpect(jsonPath("$", hasSize(1)));
        cashier(get("/api/admin/audit")).andExpect(status().isForbidden());
    }

    @Test
    void failedActionLeavesNoRecord() throws Exception {
        long id = create("+996555200003");
        cashier(post("/api/cashier/orders/{id}/mark-paid", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"ONLINE\"}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log", Integer.class)).isZero();
    }

    private long create(String phone) throws Exception {
        String body = cashier(post("/api/cashier/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(CreateOrderApiTest.body("PICKUP", "CASH", phone, "")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private ResultActions cashier(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + CASHIER));
    }
}
