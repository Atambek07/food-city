package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** {@code POST /api/orders/{token}/cancel}: гость отменяет, только пока кухня не приняла (ТЗ §3), иначе 409. */
class GuestCancelApiTest extends OrderApiTestBase {

    @Autowired
    OrderStatusService statusService;

    @BeforeEach
    void coreAnswers() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), table(1)));
    }

    @Test
    void guestCancelsNewOrder() throws Exception {
        String token = create().read("$.publicToken");

        mvc.perform(post("/api/orders/{token}/cancel", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.venueOrders[*].status", everyItem(is("CANCELLED"))));
        mvc.perform(post("/api/orders/{token}/cancel", token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Заказ уже отменён"));
    }

    @Test
    void afterKitchenAcceptedGuestCannotCancel() throws Exception {
        var created = create();
        Integer pizzaId = created.read("$.venueOrders[1].id");
        statusService.accept(pizzaId.longValue(), 15, "15");

        mvc.perform(post("/api/orders/{token}/cancel", (String) created.read("$.publicToken")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/conflict"))
                .andExpect(jsonPath("$.detail").value("Кухня уже приняла заказ, отменить нельзя"));
    }

    @Test
    void handedOverOrderIsAlreadyGiven() throws Exception {
        var created = create();
        for (int i = 0; i < 2; i++) {
            long id = ((Integer) created.read("$.venueOrders[" + i + "].id")).longValue();
            statusService.accept(id, 10, "15");
            statusService.markReady(id, "15");
            statusService.handOver(id, "7");
        }

        mvc.perform(post("/api/orders/{token}/cancel", (String) created.read("$.publicToken")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Заказ уже выдан"));
    }

    @Test
    void unknownTokenIs404() throws Exception {
        mvc.perform(post("/api/orders/{token}/cancel", "B".repeat(32))).andExpect(status().isNotFound());
    }

    private com.jayway.jsonpath.DocumentContext create() throws Exception {
        String body = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(CreateOrderApiTest.dineIn("CASH", "+996555400001")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.parse(body);
    }
}
