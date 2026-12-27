package kg.foodcity.order.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.Map;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.order.client.CoreClient;
import kg.foodcity.order.staffrequest.HandoverExpiryScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** R5a (ТЗ v1.0 §6.5): запросы сотрудников и передача стола с подтверждением. Официанты 7 и 60 — на смене в зале 1. */
class StaffRequestApiTest extends OrderApiTestBase {

    private static final String AIGUL = TestJwt.access("7", "WAITER", Map.of("hallId", 1L, "name", "Айгуль"));
    private static final String BEK = TestJwt.access("60", "WAITER", Map.of("hallId", 1L, "name", "Бек"));
    private static final String CASHIER = TestJwt.access("50", "CASHIER", Map.of("name", "Касса"));

    @Autowired
    HandoverExpiryScheduler expiry;

    @BeforeEach
    void table107() {
        when(coreClient.table(any())).thenReturn(new CoreClient.TablePublic(7L, "1-07", 4, new CoreClient.HallRef(1L)));
        jdbc.update("UPDATE staff_shift SET user_name = CASE user_id WHEN 7 THEN 'Айгуль' ELSE 'Бек' END");
    }

    @Test
    void handoverNeedsConfirmationAndChangesWaiterAtOnce() throws Exception {
        long visit = openTable();
        as(AIGUL, get("/api/staff/colleagues"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].userId").value(60))
                .andExpect(jsonPath("$[0].name").value("Бек"));

        long id = idOf(as(AIGUL, json(post("/api/staff/requests"),
                "{\"type\":\"HANDOVER\",\"visitId\":" + visit + ",\"toUserId\":60,\"text\":\"ухожу на обед\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.toName").value("Бек"))
                .andExpect(jsonPath("$.tableNumber").value("1-07"))
                .andExpect(jsonPath("$.expiresAt").isNotEmpty()));
        // повтор, чужой стол, сам себе, кассир — отказ
        as(AIGUL, json(post("/api/staff/requests"), "{\"type\":\"HANDOVER\",\"visitId\":" + visit + ",\"toUserId\":60}"))
                .andExpect(status().isConflict());
        as(BEK, json(post("/api/staff/requests"), "{\"type\":\"HANDOVER\",\"visitId\":" + visit + ",\"toUserId\":7}"))
                .andExpect(status().isForbidden());
        as(AIGUL, json(post("/api/staff/requests"), "{\"type\":\"HANDOVER\",\"visitId\":" + visit + ",\"toUserId\":7}"))
                .andExpect(status().isBadRequest());
        as(CASHIER, json(post("/api/staff/requests"), "{\"type\":\"HANDOVER\",\"visitId\":" + visit + ",\"toUserId\":60}"))
                .andExpect(status().isForbidden());

        // до подтверждения стол у Айгуль; подтвердить может только адресат
        assertThat(waiterOf(visit)).isEqualTo(7L);
        as(AIGUL, post("/api/staff/requests/" + id + "/accept")).andExpect(status().isForbidden());
        as(BEK, get("/api/staff/requests")).andExpect(jsonPath("$[0].forMe").value(true));
        as(BEK, post("/api/staff/requests/" + id + "/accept"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertThat(waiterOf(visit)).isEqualTo(60L);
        as(BEK, get("/api/visits")).andExpect(jsonPath("$[0].mine").value(true));
        as(BEK, post("/api/staff/requests/" + id + "/accept")).andExpect(status().isConflict());
        assertThat(jdbc.queryForList("SELECT details ->> 'to' FROM audit_log WHERE action = 'VISIT_HANDOVER'"
                + " AND entity_id = ?", String.class, String.valueOf(visit))).containsExactly("60");
    }

    @Test
    void unconfirmedHandoverExpiresAndTableStaysWithFormerWaiter() throws Exception {
        long visit = openTable();
        long id = idOf(as(AIGUL, json(post("/api/staff/requests"),
                "{\"type\":\"HANDOVER\",\"visitId\":" + visit + ",\"toUserId\":60}")).andExpect(status().isCreated()));
        jdbc.update("UPDATE staff_request SET created_at = now() - interval '11 minutes' WHERE id = ?", id);

        as(BEK, post("/api/staff/requests/" + id + "/accept")).andExpect(status().isConflict());
        expiry.expireOverdue();
        assertThat(jdbc.queryForObject("SELECT status FROM staff_request WHERE id = ?", String.class, id)).isEqualTo("EXPIRED");
        assertThat(waiterOf(visit)).isEqualTo(7L);
        // просроченный не мешает новой передаче
        as(AIGUL, json(post("/api/staff/requests"), "{\"type\":\"HANDOVER\",\"visitId\":" + visit + ",\"toUserId\":60}"))
                .andExpect(status().isCreated());
    }

    @Test
    void declineKeepsWaiterAndHelpGoesToWholeHall() throws Exception {
        long visit = openTable();
        long handover = idOf(as(AIGUL, json(post("/api/staff/requests"),
                "{\"type\":\"HANDOVER\",\"visitId\":" + visit + ",\"toUserId\":60}")));
        as(BEK, post("/api/staff/requests/" + handover + "/decline")).andExpect(jsonPath("$.status").value("DECLINED"));
        assertThat(waiterOf(visit)).isEqualTo(7L);

        long help = idOf(as(AIGUL, json(post("/api/staff/requests"), "{\"type\":\"HELP\",\"text\":\"  большой стол  \"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.text").value("большой стол")));
        as(BEK, get("/api/staff/requests"))
                .andExpect(jsonPath("$[0].id").value(help))
                .andExpect(jsonPath("$[0].forMe").value(true))
                .andExpect(jsonPath("$[0].fromName").value("Айгуль"));
        as(BEK, post("/api/staff/requests/" + help + "/accept")).andExpect(status().isConflict());
        as(BEK, post("/api/staff/requests/" + help + "/done")).andExpect(jsonPath("$.status").value("DONE"));

        as(AIGUL, json(post("/api/staff/requests"), "{\"text\":\"без типа\"}")).andExpect(status().isBadRequest());
        as(AIGUL, json(post("/api/staff/requests"), "{\"type\":\"HELP\",\"toUserId\":999}")).andExpect(status().isConflict());
        jdbc.update("UPDATE staff_shift SET status = 'CLOSED', ended_at = now() WHERE user_id = 60");
        as(AIGUL, json(post("/api/staff/requests"), "{\"type\":\"HANDOVER\",\"visitId\":" + visit + ",\"toUserId\":60}"))
                .andExpect(status().isConflict());
    }

    private long openTable() throws Exception {
        return idOf(as(AIGUL, json(post("/api/visits"), "{\"tableQrToken\":\"qr-1-07\",\"guests\":2}"))
                .andExpect(status().isCreated()), "$.visit.id");
    }

    private Long waiterOf(long visit) {
        return jdbc.queryForObject("SELECT waiter_id FROM table_visit WHERE id = ?", Long.class, visit);
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static long idOf(ResultActions result) throws Exception {
        return idOf(result, "$.id");
    }

    private static long idOf(ResultActions result, String path) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), path)).longValue();
    }
}
