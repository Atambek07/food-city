package kg.foodcity.order.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.Map;
import kg.foodcity.order.TestJwt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** {@code /api/admin/promos} (order.yaml): CRUD, код в верхнем регистре, дубль → 409, применявшийся → 409. */
class PromoAdminApiTest extends OrderApiTestBase {

    private static final String ADMIN = "Bearer " + TestJwt.access("1", "ADMIN", Map.of());

    @BeforeEach
    void cleanPromos() {
        jdbc.execute("TRUNCATE promo RESTART IDENTITY CASCADE");
    }

    @Test
    void crudRoundTrip() throws Exception {
        long id = idOf(send(post("/api/admin/promos"), """
                {"code":"newYear-25","type":"PERCENT","value":"10","scope":"ALL"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("NEWYEAR-25"))
                .andExpect(jsonPath("$.value").value("10.00"))
                .andExpect(jsonPath("$.minTotal").value("0.00"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.usedCount").value(0))
                .andExpect(jsonPath("$.version").value(0)));

        mvc.perform(get("/api/admin/promos/{id}", id).header("Authorization", ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("ALL"));
        send(put("/api/admin/promos/" + id), """
                {"code":"NEWYEAR-25","type":"FIXED","value":"100.00","minTotal":"500.00","scope":"VENUE",
                 "venueId":2,"usageLimit":10,"perPhoneLimit":1,"active":false,
                 "startsAt":"2026-12-25T00:00:00+06:00","endsAt":"2027-01-10T00:00:00+06:00"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("FIXED"))
                .andExpect(jsonPath("$.venueId").value(2))
                .andExpect(jsonPath("$.usageLimit").value(10))
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.version").value(1));
        mvc.perform(get("/api/admin/promos").header("Authorization", ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        mvc.perform(delete("/api/admin/promos/{id}", id).header("Authorization", ADMIN))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/promos/{id}", id).header("Authorization", ADMIN))
                .andExpect(status().isNotFound());
    }

    @Test
    void duplicateCodeIgnoringCaseIs409() throws Exception {
        send(post("/api/admin/promos"), promo("SALE")).andExpect(status().isCreated());
        long other = idOf(send(post("/api/admin/promos"), promo("OTHER")));

        send(post("/api/admin/promos"), promo("sale"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/conflict"));
        send(put("/api/admin/promos/" + other), promo("Sale")).andExpect(status().isConflict());
    }

    @Test
    void invalidRequestIs400WithFields() throws Exception {
        send(post("/api/admin/promos"), """
                {"code":"BIG","type":"PERCENT","value":"150","scope":"ALL"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("value")));
        send(post("/api/admin/promos"), """
                {"code":"SHOP","type":"FIXED","value":"50","scope":"VENUE"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("venueId")));
        send(post("/api/admin/promos"), """
                {"code":"a b","type":"FIXED","value":"0","scope":"ALL","usageLimit":0}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("code")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("value")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("usageLimit")));
        send(post("/api/admin/promos"), """
                {"code":"LATE","type":"FIXED","value":"50","scope":"ALL",
                 "startsAt":"2027-01-10T00:00:00+06:00","endsAt":"2026-12-25T00:00:00+06:00"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("endsAt")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM promo", Integer.class)).isZero();
    }

    @Test
    void onlyAdmin() throws Exception {
        String cashier = "Bearer " + TestJwt.access("2", "CASHIER", Map.of());
        mvc.perform(get("/api/admin/promos").header("Authorization", cashier)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/promos").header("Authorization", cashier)
                        .contentType(MediaType.APPLICATION_JSON).content(promo("SALE")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/promos")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/promos").contentType(MediaType.APPLICATION_JSON).content(promo("SALE")))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/admin/promos/{id}", 1)).andExpect(status().isUnauthorized());
    }

    @Test
    void usedPromoCannotBeDeletedOrLimitedBelowUsage() throws Exception {
        long id = idOf(send(post("/api/admin/promos"), promo("USED")));
        jdbc.update("UPDATE promo SET used_count = 2 WHERE id = ?", id);

        mvc.perform(delete("/api/admin/promos/{id}", id).header("Authorization", ADMIN))
                .andExpect(status().isConflict());
        send(put("/api/admin/promos/" + id), """
                {"code":"USED","type":"FIXED","value":"50","scope":"ALL","usageLimit":1}""")
                .andExpect(status().isConflict());
        // правка админа не затирает счётчик использований
        send(put("/api/admin/promos/" + id), """
                {"code":"USED","type":"FIXED","value":"70","scope":"ALL","usageLimit":2,"active":false}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usedCount").value(2));
        assertThat(jdbc.queryForObject("SELECT used_count FROM promo WHERE id = ?", Integer.class, id)).isEqualTo(2);
        mvc.perform(delete("/api/admin/promos/{id}", 999).header("Authorization", ADMIN))
                .andExpect(status().isNotFound());
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
        return mvc.perform(request.header("Authorization", ADMIN).contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private static String promo(String code) {
        return "{\"code\":\"" + code + "\",\"type\":\"FIXED\",\"value\":\"50\",\"scope\":\"ALL\"}";
    }

    private static long idOf(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }
}
