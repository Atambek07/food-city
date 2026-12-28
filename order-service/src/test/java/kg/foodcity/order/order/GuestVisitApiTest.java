package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.order.client.CoreClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** R7 (ТЗ v1.0 §6.8): гость по QR стола — статус блюд своего визита, вызов официанта, счёт, пожелание. */
class GuestVisitApiTest extends OrderApiTestBase {

    private static final String ADMIN = TestJwt.access("1", "ADMIN", Map.of("name", "Админ"));
    private static final String AIGUL = TestJwt.access("7", "WAITER", Map.of("hallId", 1L, "name", "Айгуль"));
    private static final String BEK = TestJwt.access("60", "WAITER", Map.of("hallId", 1L, "name", "Бек"));
    private static final String TABLE = "/api/guest/tables/qr-1-07";

    @BeforeEach
    void table107() {
        when(coreClient.table(any())).thenReturn(new CoreClient.TablePublic(7L, "1-07", 4, new CoreClient.HallRef(1L)));
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), table(1)));
        jdbc.update("UPDATE staff_shift SET user_name = CASE user_id WHEN 7 THEN 'Айгуль' ELSE 'Бек' END");
    }

    @Test
    void guestSeesOwnVisitAndCallsWaiterOncePerCooldown() throws Exception {
        // стол не открыт — гостю нечего показывать и некого звать
        mvc.perform(get(TABLE)).andExpect(status().isNotFound());

        as(AIGUL, json(post("/api/visits"), "{\"tableQrToken\":\"qr-1-07\",\"guests\":2}")).andExpect(status().isCreated());
        String token = JsonPath.read(mvc.perform(get(TABLE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.tableNumber").value("1-07"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andReturn().getResponse().getContentAsString(), "$.token");
        // счёт без заказов не просят
        guest(token, "{\"type\":\"GUEST_BILL\"}").andExpect(status().isConflict());

        as(AIGUL, post("/api/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(CreateOrderApiTest.dineIn("CASH", "+996555300901")))
                .andExpect(status().isCreated());
        jdbc.update("UPDATE order_item SET comment = 'секрет кухни'");
        jdbc.update("UPDATE venue_order SET status = 'COOKING', accepted_at = now(), eta_minutes = 15");
        mvc.perform(get(TABLE))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].status").value("COOKING"))
                .andExpect(jsonPath("$.items[0].etaAt").isNotEmpty())
                .andExpect(jsonPath("$.total").isNotEmpty())
                // ни комментариев, ни официанта, ни телефона гостя
                .andExpect(content().string(not(containsString("секрет"))))
                .andExpect(content().string(not(containsString("waiter"))))
                .andExpect(content().string(not(containsString("+996"))));

        // вызов: официант стола видит его у себя, «Зал» — сразу
        long call = idOf(guest(token, "{\"type\":\"GUEST_CALL\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.calls[0].type").value("GUEST_CALL"))
                .andExpect(jsonPath("$.calls[0].status").value("OPEN")), "$.calls[0].id");
        as(AIGUL, get("/api/staff/requests")).andExpect(jsonPath("$[0].id").value(call))
                .andExpect(jsonPath("$[0].forMe").value(true))
                .andExpect(jsonPath("$[0].fromName").value("Гость"))
                .andExpect(jsonPath("$[0].tableNumber").value("1-07"));
        as(BEK, get("/api/staff/requests")).andExpect(jsonPath("$", hasSize(0)));
        as(ADMIN, get("/api/admin/floor?hallId=1")).andExpect(jsonPath("$.alerts[0].type").value("GUEST_CALL"))
                .andExpect(jsonPath("$.alerts[0].severity").value("WARN"))
                .andExpect(jsonPath("$.alerts[0].tableNumber").value("1-07"));
        jdbc.update("UPDATE staff_request SET created_at = now() - interval '4 minutes' WHERE id = ?", call);
        as(ADMIN, get("/api/admin/floor?hallId=1")).andExpect(jsonPath("$.alerts[0].severity").value("CRITICAL"));

        // повторное нажатие — тот же вызов, второго не появляется
        guest(token, "{\"type\":\"GUEST_CALL\"}").andExpect(jsonPath("$.calls[0].id").value(call));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_request", Integer.class)).isEqualTo(1);

        // официант подошёл; новый вызов — только после паузы (PT2M ⚠)
        as(AIGUL, post("/api/staff/requests/" + call + "/done")).andExpect(jsonPath("$.status").value("DONE"));
        jdbc.update("UPDATE staff_request SET created_at = now() - interval '1 minute' WHERE id = ?", call);
        guest(token, "{\"type\":\"GUEST_CALL\"}").andExpect(status().isConflict());
        jdbc.update("UPDATE staff_request SET created_at = now() - interval '3 minutes' WHERE id = ?", call);
        guest(token, "{\"type\":\"GUEST_CALL\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.calls[0].id").value(not(call)));

        // счёт и пожелание; сотрудник не может выдать себя за гостя
        guest(token, "{\"type\":\"GUEST_BILL\"}").andExpect(jsonPath("$.calls[0].type").value("GUEST_BILL"));
        guest(token, "{\"type\":\"GUEST_WISH\",\"text\":\"  \"}").andExpect(status().isBadRequest());
        guest(token, "{\"type\":\"GUEST_WISH\",\"text\":\" без лука, пожалуйста \"}")
                .andExpect(jsonPath("$.calls[0].text").value("без лука, пожалуйста"));
        guest(token, "{\"type\":\"HELP\"}").andExpect(status().isBadRequest());
        as(AIGUL, json(post("/api/staff/requests"), "{\"type\":\"GUEST_CALL\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void callGoesToSubstituteOnBreakAndClosedVisitTokenIsDead() throws Exception {
        long visit = idOf(as(AIGUL, json(post("/api/visits"), "{\"tableQrToken\":\"qr-1-07\",\"guests\":2}"))
                .andExpect(status().isCreated()), "$.visit.id");
        String token = JsonPath.read(mvc.perform(get(TABLE)).andReturn().getResponse().getContentAsString(), "$.token");

        // Айгуль на перерыве, подменяет Бек — вызов уходит ему
        jdbc.update("UPDATE staff_shift SET status = 'ON_BREAK' WHERE user_id = 7");
        jdbc.update("INSERT INTO shift_break (shift_id, started_at, substitute_user_id)"
                + " SELECT id, now(), 60 FROM staff_shift WHERE user_id = 7");
        guest(token, "{\"type\":\"GUEST_CALL\"}").andExpect(status().isOk());
        as(BEK, get("/api/staff/requests")).andExpect(jsonPath("$[0].type").value("GUEST_CALL"))
                .andExpect(jsonPath("$[0].forMe").value(true));

        // Айгуль ушла со смены без подмены — пожелание всем официантам зала
        jdbc.update("DELETE FROM shift_break");
        jdbc.update("UPDATE staff_shift SET status = 'CLOSED', ended_at = now() WHERE user_id = 7");
        guest(token, "{\"type\":\"GUEST_WISH\",\"text\":\"ещё салфеток\"}").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT to_user_id FROM staff_request WHERE type = 'GUEST_WISH'", Long.class))
                .isNull();
        as(BEK, get("/api/staff/requests")).andExpect(jsonPath("$[?(@.type == 'GUEST_WISH')].forMe").value(true));

        // стол закрыт: старый телефон больше ничего не может, по QR — снова «стол не открыт»
        jdbc.update("UPDATE table_visit SET status = 'CLOSED', closed_at = now() WHERE id = ?", visit);
        guest(token, "{\"type\":\"GUEST_WISH\",\"text\":\"ещё\"}").andExpect(status().isConflict());
        mvc.perform(get(TABLE)).andExpect(status().isNotFound());
        guest("нет-такого", "{\"type\":\"GUEST_CALL\"}").andExpect(status().isNotFound());
    }

    private ResultActions guest(String token, String body) throws Exception {
        return mvc.perform(json(post("/api/guest/visits/" + token + "/requests"), body));
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static long idOf(ResultActions result, String path) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), path)).longValue();
    }
}
