package kg.foodcity.core.common.monitoring;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kg.foodcity.core.StaffTokens;
import kg.foodcity.core.TestcontainersConfiguration;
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
        // order в тестах нет (http://order.test): соседний сервис DOWN, но readiness выше от него не зависит
        mvc.perform(get("/actuator/health")).andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/health").with(StaffTokens.staff("ADMIN", null)))
                .andExpect(jsonPath("$.components.db.status").value("UP"))
                .andExpect(jsonPath("$.components.orderService.status").value("DOWN"))
                .andExpect(jsonPath("$.components.orderService.details.responseTimeMs").exists());
    }

    @Test
    void metricsAndInfoOnlyForAdmin() throws Exception {
        mvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/metrics").with(StaffTokens.staff("COOK", 1L))).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/metrics/jvm.memory.used").with(StaffTokens.staff("ADMIN", null)))
                .andExpect(status().isOk());
        mvc.perform(get("/actuator/info").with(StaffTokens.staff("ADMIN", null))).andExpect(status().isOk())
                .andExpect(jsonPath("$.build.artifact").value("core-service"));
    }

    @Test
    void prometheusIsOpenForScraper() throws Exception {
        mvc.perform(get("/api/venues")).andExpect(status().isOk());
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isOk())
                .andExpect(content().string(containsString("http_server_requests_seconds_bucket")))
                .andExpect(content().string(containsString("application=\"core-service\"")));
    }

    @Test
    void errorCarriesRequestIdFromHeader() throws Exception {
        mvc.perform(get("/api/admin/venues").header("X-Request-Id", "test-req-1"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Request-Id", "test-req-1"))
                .andExpect(jsonPath("$.requestId").value("test-req-1"));
    }
}
