package kg.foodcity.core.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import kg.foodcity.core.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;

/**
 * Границы доступа по ролям (ТЗ §4, x-roles в core.yaml). Многих контроллеров ещё нет: «прошёл защиту» значит
 * ответ не 401 и не 403 (дальше будет 404/405, пока путь не реализован).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SecurityRulesTest {

    @Autowired
    MockMvc mvc;

    @Test
    void guestSeesPublicCatalogButNotAdmin() throws Exception {
        mvc.perform(get("/api/venues")).andExpect(status().isOk());
        mvc.perform(get("/api/admin/venues")).andExpect(status().isUnauthorized());
    }

    @Test
    void adminPathsOnlyForAdmin() throws Exception {
        mvc.perform(get("/api/admin/venues").with(as("ADMIN"))).andExpect(status().isOk());
        mvc.perform(get("/api/admin/venues").with(as("VENUE_MANAGER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("/problems/forbidden"));
        mvc.perform(get("/api/admin/venues").with(as("CUSTOMER"))).andExpect(status().isForbidden());
    }

    @Test
    void manageIsForVenueManagerAndStopListAlsoForCook() throws Exception {
        // у настоящего менеджера в токене есть его точка: без venueId OwnershipGuard отвечает 403 (контроллер — BK-04)
        mvc.perform(get("/api/manage/categories").with(as("VENUE_MANAGER").jwt(token -> token.claim("venueId", 1L))))
                .andExpect(passesSecurity());
        mvc.perform(get("/api/manage/categories").with(as("COOK"))).andExpect(status().isForbidden());
        mvc.perform(patch("/api/manage/dishes/1/availability").with(as("COOK"))).andExpect(passesSecurity());
        mvc.perform(patch("/api/manage/dishes/1/availability").with(as("CASHIER"))).andExpect(status().isForbidden());
    }

    @Test
    void cashierAndCustomerAreaBoundaries() throws Exception {
        mvc.perform(get("/api/cashier/reservations").with(as("CASHIER"))).andExpect(passesSecurity());
        mvc.perform(get("/api/cashier/reservations").with(as("WAITER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/me/reservations").with(as("CUSTOMER"))).andExpect(passesSecurity());
        mvc.perform(get("/api/me/reservations").with(as("COOK"))).andExpect(status().isForbidden());
    }

    @Test
    void eachStaffRoleIsKeptOutOfOtherAreas() throws Exception {
        for (String role : new String[] {"CUSTOMER", "COOK", "VENUE_MANAGER", "WAITER", "CASHIER"}) {
            mvc.perform(get("/api/admin/venues").with(as(role))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/cashier/reservations").with(as("VENUE_MANAGER"))).andExpect(status().isForbidden());
        // AT-03 №14 не решён: у ADMIN пока нет доступа к меню точки
        mvc.perform(get("/api/manage/categories").with(as("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/me").with(as("COOK"))).andExpect(passesSecurity());
    }

    @Test
    void internalNeedsKeyNotJwt() throws Exception {
        mvc.perform(post("/internal/quote")).andExpect(status().isForbidden());
        // закодированная буква не обходит проверку ключа
        mvc.perform(post(URI.create("/%69nternal/quote"))).andExpect(status().isForbidden());
        mvc.perform(post("/internal/quote").header("X-Internal-Key", "wrong")).andExpect(status().isForbidden());
        // JWT админа не заменяет ключ
        mvc.perform(post("/internal/quote").with(as("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(post("/internal/quote").header("X-Internal-Key", "test-only-internal-key"))
                .andExpect(passesSecurity());
    }

    private static JwtRequestPostProcessor as(String role) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private static ResultMatcher passesSecurity() {
        return result -> assertThat(result.getResponse().getStatus()).isNotIn(401, 403);
    }
}
