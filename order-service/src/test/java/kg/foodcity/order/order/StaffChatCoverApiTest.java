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
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Map;
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
import org.springframework.beans.factory.annotation.Autowired;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.order.client.CoreClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class StaffChatCoverApiTest extends OrderApiTestBase {

    private static final String AIGUL = TestJwt.access("7", "WAITER", Map.of("hallId", 1L, "name", "Айгуль"));
    private static final String BEK = TestJwt.access("60", "WAITER", Map.of("hallId", 1L, "name", "Бек"));
    private static final String CASHIER = TestJwt.access("50", "CASHIER", Map.of("name", "Касса"));


    @BeforeEach
    void table107() {
        jdbc.update("DELETE FROM staff_message");
        when(coreClient.table(any())).thenReturn(new CoreClient.TablePublic(7L, "1-07", 4, new CoreClient.HallRef(1L)));
        jdbc.update("UPDATE staff_shift SET user_name = CASE user_id WHEN 7 THEN 'Айгуль' ELSE 'Бек' END");
    }

    private static final String CHAT = "/api/staff/chat";
    private static final String BREAK = "/api/staff/shifts/break/start";

    @Test
    void commonChatAndContactsAcrossRoles(@Autowired Clock clock, @Autowired SettingService settings,
            @Autowired OrderNumberService numbers) throws Exception {
        as(CASHIER, post("/api/staff/shifts/start")).andExpect(status().isOk());
        as(CASHIER, get(CHAT + "/contacts")).andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].role").value("WAITER"));
        as(AIGUL, json(post(CHAT), "{\"text\":\"  Привет  \"}")).andExpect(status().isCreated());
        as(CASHIER, get(CHAT)).andExpect(jsonPath("$[0].text").value("Привет"))
                .andExpect(jsonPath("$[0].fromName").value("Айгуль"));
        var start = numbers.businessDate(OffsetDateTime.now(clock)).atTime(settings.getTime(SettingKey.WORKDAY_START))
                .atZone(clock.getZone()).toOffsetDateTime();
        jdbc.update("UPDATE staff_message SET created_at = ?", start);
        as(BEK, get(CHAT)).andExpect(jsonPath("$", hasSize(1)));
        jdbc.update("UPDATE staff_message SET created_at = ?", start.minusSeconds(1));
        as(BEK, get(CHAT)).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void privateHistoryOnlyForParticipants() throws Exception {
        as(CASHIER, post("/api/staff/shifts/start"));
        as(AIGUL, json(post(CHAT), "{\"toUserId\":60,\"text\":\"личное\"}")).andExpect(status().isCreated());
        as(BEK, json(post(CHAT), "{\"toUserId\":7,\"text\":\"ответ\"}")).andExpect(status().isCreated());
        as(BEK, get(CHAT + "?with=7")).andExpect(jsonPath("$", hasSize(2)));
        as(AIGUL, get(CHAT + "?with=60")).andExpect(jsonPath("$", hasSize(2)));
        as(CASHIER, get(CHAT + "?with=7")).andExpect(jsonPath("$", hasSize(0)));
        as(BEK, get(CHAT)).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void chatRequiresShiftAndText() throws Exception {
        as(CASHIER, get(CHAT)).andExpect(status().isConflict());
        as(CASHIER, json(post(CHAT), "{\"text\":\"а\"}")).andExpect(status().isConflict());
        as(BEK, json(post(CHAT), "{\"toUserId\":50,\"text\":\"а\"}")).andExpect(status().isConflict());
        as(BEK, json(post(CHAT), "{\"text\":\"  \"}")).andExpect(status().isBadRequest());
    }

    @Test
    void coverFollowsBreakWithoutHandover() throws Exception {
        long visit = openTable();
        as(AIGUL, json(post(BREAK), "{\"substituteUserId\":60}")).andExpect(status().isOk());
        as(BEK, get("/api/visits")).andExpect(jsonPath("$[0].coverFor").value("Айгуль"))
                .andExpect(jsonPath("$[0].mine").value(false));
        assertThat(waiterOf(visit)).isEqualTo(7L);
        as(AIGUL, post("/api/staff/shifts/break/end")).andExpect(status().isOk());
        as(BEK, get("/api/visits")).andExpect(jsonPath("$[0].coverFor").doesNotExist());
        as(AIGUL, post(BREAK)).andExpect(status().isOk());
        as(BEK, get("/api/visits")).andExpect(jsonPath("$[0].coverFor").doesNotExist());
    }

    @Test
    void coverRequiresAnotherActiveWaiterInHall() throws Exception {
        jdbc.update("UPDATE staff_shift SET hall_id = 2 WHERE user_id = 60");
        for (int id : new int[]{7, 60, 999}) {
            as(AIGUL, json(post(BREAK), "{\"substituteUserId\":" + id + "}")).andExpect(status().isConflict());
        }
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

    private static long idOf(ResultActions result, String path) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), path)).longValue();
    }
}
