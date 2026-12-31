package kg.foodcity.order.common.monitoring;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** Мониторинг и идентификатор запроса (ЛР 9, задания 5–7): кому что видно и что приходит в ответе. */
// без AutoConfigureObservability тесты Spring Boot не поднимают реестр Prometheus и /actuator/prometheus отвечает 404
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureObservability
@Import(TestcontainersConfiguration.class)
class ActuatorTest {

    private static final String ADMIN = "Bearer " + TestJwt.access("1", "ADMIN", Map.of());
    private static final String COOK = "Bearer " + TestJwt.access("2", "COOK", Map.of("venueId", 1L));

    @Autowired
    MockMvc mvc;

    @Test
    void probesArePublic() throws Exception {
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void healthDetailsOnlyForAdmin() throws Exception {
        // core в тестах нет (http://core.test): соседний сервис DOWN, но readiness выше от него не зависит
        mvc.perform(get("/actuator/health")).andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/health").header("Authorization", ADMIN))
                .andExpect(jsonPath("$.components.db.status").value("UP"))
                .andExpect(jsonPath("$.components.coreService.status").value("DOWN"));
    }

    @Test
    void metricsAndInfoOnlyForAdmin() throws Exception {
        mvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/metrics").header("Authorization", COOK)).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/metrics/foodcity.orders.active").header("Authorization", ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.measurements[0].value").value(0.0));
        mvc.perform(get("/actuator/info").header("Authorization", ADMIN)).andExpect(status().isOk())
                .andExpect(jsonPath("$.build.artifact").value("order-service"));
    }

    @Test
    void prometheusIsOpenForScraper() throws Exception {
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isOk())
                .andExpect(content().string(containsString("foodcity_orders_active")))
                .andExpect(content().string(containsString("application=\"order-service\"")));
    }

    @Test
    void errorCarriesRequestIdFromHeader() throws Exception {
        mvc.perform(get("/api/kitchen/orders").header("X-Request-Id", "test-req-2"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Request-Id", "test-req-2"))
                .andExpect(jsonPath("$.requestId").value("test-req-2"));
    }
}
