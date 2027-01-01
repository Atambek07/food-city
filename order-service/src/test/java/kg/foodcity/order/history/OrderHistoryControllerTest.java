package kg.foodcity.order.history;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.common.PageResponse;
import kg.foodcity.order.common.config.AppProperties;
import kg.foodcity.order.common.i18n.ErrorTexts;
import kg.foodcity.order.common.security.OwnershipGuard;
import kg.foodcity.order.common.security.SecurityConfig;
import kg.foodcity.order.order.OrderStatus;
import kg.foodcity.order.order.dto.StaffOrderResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Срез веб-слоя (ЛР 6, @WebMvcTest): контроллер, настоящая SecurityConfig с JWT и @PreAuthorize, сервис — mock.
 * Без базы и без остальных бинов приложения.
 */
@WebMvcTest(OrderHistoryController.class)
@Import({SecurityConfig.class, OwnershipGuard.class, ErrorTexts.class})
@EnableConfigurationProperties(AppProperties.class)
class OrderHistoryControllerTest {

    private static final PageResponse<StaffOrderResponse> EMPTY = new PageResponse<>(List.of(), 0, 0, 0);

    @Autowired
    MockMvc mvc;

    @MockitoBean
    OrderHistoryService service;

    @Test
    void adminSeesAllVenuesAndFiltersAreBound() throws Exception {
        when(service.find(any(), anyInt(), anyInt())).thenReturn(EMPTY);

        mvc.perform(get("/api/admin/orders").param("status", "ACTIVE").param("from", "2027-01-10")
                        .param("phone", "1222").param("page", "2").param("size", "50")
                        .header("Authorization", bearer("1", "ADMIN", Map.of())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));

        verify(service).find(eq(new OrderFilter(null, OrderStatus.ACTIVE, null, null,
                java.time.LocalDate.of(2027, 1, 10), null, null, "1222")), eq(2), eq(50));
    }

    @Test
    void managerSeesOnlyOwnVenue() throws Exception {
        when(service.find(any(), anyInt(), anyInt())).thenReturn(EMPTY);
        String manager = bearer("7", "VENUE_MANAGER", Map.of("venueId", 3L));

        mvc.perform(get("/api/admin/orders").param("venueId", "3").header("Authorization", manager))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/orders").param("venueId", "4").header("Authorization", manager))
                .andExpect(status().isForbidden());
        // без точки в запросе менеджер получил бы все заказы — запрещено
        mvc.perform(get("/api/admin/orders").header("Authorization", manager))
                .andExpect(status().isForbidden());
    }

    @Test
    void otherRolesAndAnonymousAreRejectedBeforeService() throws Exception {
        mvc.perform(get("/api/admin/orders").param("venueId", "3")
                        .header("Authorization", bearer("8", "COOK", Map.of("venueId", 3L))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/orders")).andExpect(status().isUnauthorized());
        verify(service, never()).find(any(), anyInt(), anyInt());
    }

    @Test
    void badPhoneIs400() throws Exception {
        mvc.perform(get("/api/admin/orders").param("phone", "12")
                        .header("Authorization", bearer("1", "ADMIN", Map.of())))
                .andExpect(status().isBadRequest());
        verify(service, never()).find(any(), anyInt(), anyInt());
    }

    private static String bearer(String subject, String role, Map<String, Object> claims) {
        return "Bearer " + TestJwt.access(subject, role, claims);
    }
}
