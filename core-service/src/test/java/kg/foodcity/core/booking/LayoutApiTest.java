package kg.foodcity.core.booking;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.ResultActions;

@WithMockUser(roles = "ADMIN")
class LayoutApiTest extends BookingTestBase {
    private ResultActions save(String items) throws Exception {
        return mvc.perform(put("/api/admin/halls/{id}/layout", hallId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"tables\":[" + items.replace("HALL", hallId.toString()) + "]}"));
    }

    @Test
    void createMoveConflictAndRetire() throws Exception {
        save("""
                {"table":{"hallId":HALL,"number":"1","capacity":4,"x":0,"y":1000}}
                """).andExpect(status().isOk()).andExpect(jsonPath("$[0].version").value(0));
        var id = tableRepository.findAll().getFirst().getId();
        String move = """
                {"id":%d,"version":0,"table":{"hallId":HALL,"number":"1","capacity":4,"x":100,"active":true}}
                """.formatted(id);
        save(move).andExpect(status().isOk()).andExpect(jsonPath("$[0].version").value(1));
        save(move).andExpect(status().isConflict());
        save(move.replace("true", "false").replace("version\":0", "version\":1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].active").value(false));
    }

    @Test
    void invalidGeometry() throws Exception {
        for (String field : new String[]{"\"x\":-1", "\"y\":1001", "\"width\":0", "\"height\":1001"}) {
            save("""
                    {"table":{"hallId":HALL,"number":"1","capacity":4,%s}}
                    """.formatted(field)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void bookingBlocksRemovalAndRollsBackBatch() throws Exception {
        var first = saveTable(hallId, "1", 4, null);
        var second = saveTable(hallId, "2", 4, null);
        saveReservation(second.getId(), null, tomorrowAt(19), tomorrowAt(21), ReservationStatus.PENDING, "+996555000001");
        save("""
                {"id":%d,"version":0,"table":{"hallId":HALL,"number":"1","capacity":6}},
                {"id":%d,"version":0,"table":{"hallId":HALL,"number":"2","capacity":4,"active":false}}
                """.formatted(first.getId(), second.getId())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("У стола 2 есть брони на")));
        org.assertj.core.api.Assertions.assertThat(tableRepository.findById(first.getId()).orElseThrow().getCapacity())
                .isEqualTo(4);
    }
}
