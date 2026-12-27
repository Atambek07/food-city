package kg.foodcity.order.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import kg.foodcity.order.TestJwt;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.web.servlet.ResultActions;

class AssignmentApiTest extends OrderApiTestBase {
    private static final String ADMIN = "Bearer " + TestJwt.access("9", "ADMIN", Map.of());
    private static final String WAITER = "Bearer " + TestJwt.access("7", "WAITER", Map.of("hallId", 1L));
    private static final String API = "/api/admin/assignments";
    private static final String ME = "/api/staff/assignments/me";

    private ResultActions assign(int shift, String tables) throws Exception {
        return mvc.perform(put(API + "/" + shift).header("Authorization", ADMIN)
                .contentType("application/json").content("{\"tables\":" + tables + "}"));
    }

    @Test
    void reassignWithVisit() throws Exception {
        jdbc.update("UPDATE staff_shift SET user_name = 'Алия' WHERE id = 1");
        assign(1, "[\"1-07\",\"2\"]").andExpect(status().isNoContent());
        jdbc.update("""
                INSERT INTO table_visit(public_token,hall_id,table_number,waiter_id,status,opened_at)
                VALUES ('test',1,'1-07',7,'OPEN',now())
                """);
        mvc.perform(post("/api/staff/shifts/end").header("Authorization", WAITER)).andExpect(status().isConflict());
        mvc.perform(get(ME).header("Authorization", WAITER)).andExpect(jsonPath("$.length()").value(2));
        assign(2, "[\"1-07\"]").andExpect(status().isNoContent());
        mvc.perform(get(API + "?hallId=1").header("Authorization", ADMIN))
                .andExpect(jsonPath("$[0].userName").value("Алия"))
                .andExpect(jsonPath("$[0].status").value("ON_SHIFT"))
                .andExpect(jsonPath("$[1].tables[0]").value("1-07"));
        mvc.perform(get(ME).header("Authorization", WAITER)).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0]").value("2"));
        assertEquals(60, jdbc.queryForObject("SELECT waiter_id FROM table_visit", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM table_assignment WHERE to_at IS NOT NULL", Integer.class));
        assertEquals("true", jdbc.queryForObject("""
                SELECT details->>'byAdmin' FROM audit_log WHERE action='VISIT_HANDOVER'
                AND actor_id='9' ORDER BY id DESC LIMIT 1
                """, String.class));
        assertEquals("1-07", jdbc.queryForObject("""
                SELECT details->'tables'->>0 FROM audit_log WHERE action='TABLE_ASSIGN'
                AND actor_id='9' ORDER BY id DESC LIMIT 1
                """, String.class));
    }

    @Test
    void uniqueAndClose() throws Exception {
        assign(1, "[\"3\",\"4\"]").andExpect(status().isNoContent());
        assign(1, "[\"3\"]").andExpect(status().isNoContent());
        assertThrows(DuplicateKeyException.class, () -> jdbc.update("""
                INSERT INTO table_assignment(shift_id,user_id,hall_id,table_number,assigned_by,from_at)
                VALUES (2,60,1,'3',9,now())
                """));
        mvc.perform(post("/api/staff/shifts/end").header("Authorization", WAITER)).andExpect(status().isOk());
        mvc.perform(get(ME).header("Authorization", WAITER)).andExpect(jsonPath("$").isEmpty());
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM table_assignment WHERE to_at IS NOT NULL", Integer.class));
        assign(1, "[]").andExpect(status().isConflict());
        assign(2, "[\"3\"]").andExpect(status().isNoContent());
    }

    @Test
    void assignmentsAreScopedToHallAndRepeatedPutPreservesHistory() throws Exception {
        jdbc.update("UPDATE staff_shift SET hall_id=2, status='ON_BREAK' WHERE id=2");
        assign(1, "[\"5\"]").andExpect(status().isNoContent());
        assign(2, "[\"5\"]").andExpect(status().isNoContent());
        assign(2, "[\"5\"]").andExpect(status().isNoContent());
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM table_assignment", Integer.class));
        mvc.perform(get(API + "?hallId=2").header("Authorization", ADMIN))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("ON_BREAK"))
                .andExpect(jsonPath("$[0].tables[0]").value("5"));
        assign(2, "[]").andExpect(status().isNoContent());
        mvc.perform(get(ME).header("Authorization", WAITER)).andExpect(jsonPath("$[0]").value("5"));
    }

    @Test
    void permissionsAndValidation() throws Exception {
        mvc.perform(get(API + "?hallId=1").header("Authorization", WAITER)).andExpect(status().isForbidden());
        mvc.perform(put(API + "/1").header("Authorization", WAITER)).andExpect(status().isForbidden());
        mvc.perform(get(ME)).andExpect(status().isUnauthorized());
        assign(1, "[\" \"]").andExpect(status().isBadRequest());
        jdbc.update("UPDATE staff_shift SET role='COOK' WHERE id=1");
        assign(1, "[]").andExpect(status().isConflict());
    }
}
