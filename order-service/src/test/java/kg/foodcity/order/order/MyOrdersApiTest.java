package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kg.foodcity.order.TestJwt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** {@code GET /api/me/orders} и причина отмены {@code cancelReason} в публичном заказе (AT-04c). */
class MyOrdersApiTest extends OrderApiTestBase {

    @Autowired
    OrderStatusService statusService;

    @BeforeEach
    void coreAnswers() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), table(1)));
    }

    @Test
    void customerSeesOnlyOwnOrdersNewestFirst() throws Exception {
        String first = create("+996555500001", customer("42")).read("$.number");
        create("+996555500002", customer("43"));
        create("+996555500003", null);
        String last = create("+996555500004", customer("42")).read("$.number");

        mvc.perform(get("/api/me/orders").header("Authorization", "Bearer " + TestJwt.access("42", "CUSTOMER", Map.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].number").value(last))
                .andExpect(jsonPath("$[1].number").value(first))
                // свои данные клиенту видны полностью (схема Order)
                .andExpect(jsonPath("$[0].customerName").value("Айгуль"))
                .andExpect(jsonPath("$[0].phone").value("+996555500004"));
    }

    @Test
    void withoutTokenIs401AndStaffIs403() throws Exception {
        mvc.perform(get("/api/me/orders")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me/orders").header("Authorization", "Bearer " + TestJwt.access("7", "CASHIER", Map.of())))
                .andExpect(status().isForbidden());
    }

    @Test
    void cancelReasonIsShownWithoutWhoCancelled() throws Exception {
        DocumentContext created = create("+996555500005", null);
        String token = created.read("$.publicToken");
        long plovId = ((Integer) created.read("$.venueOrders[0].id")).longValue();
        long pizzaId = ((Integer) created.read("$.venueOrders[1].id")).longValue();

        statusService.cancel(plovId, "Закончился плов", "15");
        mvc.perform(get("/api/orders/{token}", token))
                .andExpect(jsonPath("$.cancelReason").value(nullValue()))
                .andExpect(jsonPath("$.venueOrders[0].cancelReason").value("Закончился плов"))
                .andExpect(jsonPath("$.venueOrders[1].cancelReason").value(nullValue()))
                .andExpect(jsonPath("$.changedBy").doesNotExist())
                .andExpect(jsonPath("$.venueOrders[0].changedBy").doesNotExist());

        statusService.cancel(pizzaId, "Печь сломалась", "16");
        mvc.perform(get("/api/orders/{token}", token))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelReason").value("Печь сломалась"));
    }

    @Test
    void guestCancelHasNoReason() throws Exception {
        String token = create("+996555500006", null).read("$.publicToken");

        mvc.perform(post("/api/orders/{token}/cancel", token))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelReason").value(nullValue()));
    }

    private static RequestPostProcessor customer(String id) {
        return jwt().jwt(j -> j.subject(id).claim("role", "CUSTOMER"));
    }

    private DocumentContext create(String phone,
            RequestPostProcessor as) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                // онлайн: у каждого заказа свой стол не нужен (лимит «1 неоплаченный на стол» только для CASH)
                .content(CreateOrderApiTest.dineIn("ONLINE", phone));
        if (as != null) {
            request.with(as);
        }
        return JsonPath.parse(mvc.perform(request).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }
}
