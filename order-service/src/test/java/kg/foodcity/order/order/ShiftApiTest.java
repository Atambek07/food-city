package kg.foodcity.order.order;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import kg.foodcity.order.TestJwt;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** R1 (ТЗ v1.0 §6.4, §9.6): смена {@code ON_SHIFT ⇄ ON_BREAK → CLOSED}, одна незакрытая на сотрудника. */
class ShiftApiTest extends OrderApiTestBase {

    private static final String COOK = TestJwt.access("31", "COOK", Map.of("venueId", 1L));
    private static final String ADMIN = TestJwt.access("1", "ADMIN", Map.of());
    private static final String CUSTOMER = TestJwt.access("90", "CUSTOMER", Map.of());

    @Test
    void shiftWithBreakAndHistory() throws Exception {
        as(COOK, get("/api/staff/shifts/me")).andExpect(status().isOk()).andExpect(jsonPath("$.current").isEmpty());
        as(COOK, post("/api/staff/shifts/break/start")).andExpect(status().isConflict());

        as(COOK, post("/api/staff/shifts/start")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ON_SHIFT")).andExpect(jsonPath("$.role").value("COOK"));
        as(COOK, post("/api/staff/shifts/start")).andExpect(status().isConflict());

        as(COOK, post("/api/staff/shifts/break/start")).andExpect(jsonPath("$.status").value("ON_BREAK"))
                .andExpect(jsonPath("$.breakStartedAt").isNotEmpty());
        as(COOK, post("/api/staff/shifts/break/start")).andExpect(status().isConflict());
        as(COOK, post("/api/staff/shifts/break/end")).andExpect(jsonPath("$.status").value("ON_SHIFT"));
        as(COOK, post("/api/staff/shifts/end")).andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.endedAt").isNotEmpty());

        as(COOK, get("/api/staff/shifts/me")).andExpect(jsonPath("$.current").isEmpty())
                .andExpect(jsonPath("$.history[0].status").value("CLOSED"));
        as(COOK, post("/api/staff/shifts/start")).andExpect(status().isOk());

        String today = LocalDate.now(ZoneId.of("Asia/Bishkek")).toString();
        as(ADMIN, get("/api/admin/shifts").param("date", today)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.userId == 31)]").exists());
    }

    @Test
    void onlyStaffHasShifts() throws Exception {
        as(CUSTOMER, post("/api/staff/shifts/start")).andExpect(status().isForbidden());
        mvc.perform(post("/api/staff/shifts/start")).andExpect(status().isUnauthorized());
        as(COOK, get("/api/admin/shifts").param("date", "2026-12-27")).andExpect(status().isForbidden());
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token));
    }
}
