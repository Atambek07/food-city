package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.order.dto.CartItem;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.DeliveryAddress;
import kg.foodcity.order.order.dto.OrderResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Отзывы и рейтинг (ТЗ §6.10 [Э2], AT-14b-reviews): после COMPLETED, 1–5 звёзд + текст на подзаказ, только свой
 * заказ, один на подзаказ; рейтинг точки уходит в core; менеджер своей точки отвечает, админ скрывает.
 */
class ReviewApiTest extends OrderApiTestBase {

    private static final String CUSTOMER = TestJwt.access("77", "CUSTOMER", Map.of());
    private static final String OTHER_CUSTOMER = TestJwt.access("78", "CUSTOMER", Map.of());
    private static final String KESE_MANAGER = TestJwt.access("20", "VENUE_MANAGER", Map.of("venueId", 1L));
    private static final String TEZ_MANAGER = TestJwt.access("21", "VENUE_MANAGER", Map.of("venueId", 2L));
    private static final String ADMIN = TestJwt.access("1", "ADMIN", Map.of());

    @Autowired
    OrderService orderService;

    @Autowired
    OrderStatusService statusService;

    private int phones;

    @BeforeEach
    void coreAnswers() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), null));
    }

    @Test
    void customerReviewsOwnCompletedOrderOnce() throws Exception {
        long kese = completedOrder("77").venueOrders().get(0).id();

        review(CUSTOMER, kese, 5, "Очень вкусно")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.venueId").value(1))
                .andExpect(jsonPath("$.stars").value(5))
                .andExpect(jsonPath("$.text").value("Очень вкусно"))
                .andExpect(jsonPath("$.reply").doesNotExist());
        verify(coreClient, timeout(3000)).setVenueRating(1L, new BigDecimal("5.00"), 1);

        review(CUSTOMER, kese, 4, null).andExpect(status().isConflict());
        review(OTHER_CUSTOMER, completedOrder("77").venueOrders().get(0).id(), 4, null).andExpect(status().isForbidden());
        review(CUSTOMER, kese, 6, null).andExpect(status().isBadRequest());
        review(CUSTOMER, 999999L, 5, null).andExpect(status().isNotFound());
        mvc.perform(post("/api/reviews").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void notCompletedOrAnonymousOrderCannotBeReviewed() throws Exception {
        OrderResponse active = order("77");
        review(CUSTOMER, active.venueOrders().get(0).id(), 5, null).andExpect(status().isConflict());
        OrderResponse guest = completedOrder(null);
        review(CUSTOMER, guest.venueOrders().get(0).id(), 5, null).andExpect(status().isForbidden());
    }

    @Test
    void ratingIsAverageOfVisibleReviewsAndAdminHides() throws Exception {
        long first = id(review(CUSTOMER, completedOrder("77").venueOrders().get(0).id(), 5, "Отлично"));
        review(CUSTOMER, completedOrder("77").venueOrders().get(0).id(), 4, "Хорошо").andExpect(status().isCreated());
        verify(coreClient, timeout(3000)).setVenueRating(1L, new BigDecimal("4.50"), 2);

        mvc.perform(get("/api/reviews").param("venueId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].text").value("Хорошо"));

        mvc.perform(patch("/api/admin/reviews/{id}/hidden", first).header("Authorization", "Bearer " + ADMIN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"hidden\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(true));
        verify(coreClient, timeout(3000)).setVenueRating(1L, new BigDecimal("4.00"), 1);
        mvc.perform(get("/api/reviews").param("venueId", "1")).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/admin/reviews").param("venueId", "1").header("Authorization", "Bearer " + ADMIN))
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(patch("/api/admin/reviews/{id}/hidden", first).header("Authorization", "Bearer " + KESE_MANAGER)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"hidden\":false}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void managerRepliesOnlyInOwnVenue() throws Exception {
        long id = id(review(CUSTOMER, completedOrder("77").venueOrders().get(0).id(), 3, "Долго ждали"));

        reply(TEZ_MANAGER, id, "Нам жаль").andExpect(status().isForbidden());
        reply(KESE_MANAGER, id, "Спасибо, исправимся").andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Спасибо, исправимся"));
        reply(KESE_MANAGER, id, " ").andExpect(status().isBadRequest());
        reply(KESE_MANAGER, 999999L, "нет").andExpect(status().isNotFound());

        mvc.perform(get("/api/manage/reviews").header("Authorization", "Bearer " + KESE_MANAGER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reply").value("Спасибо, исправимся"));
        mvc.perform(get("/api/manage/reviews").header("Authorization", "Bearer " + TEZ_MANAGER))
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/reviews").param("venueId", "1")).andExpect(jsonPath("$[0].reply").value("Спасибо, исправимся"));
    }

    private ResultActions review(String token, long venueOrderId, int stars, String text) throws Exception {
        String body = "{\"venueOrderId\":" + venueOrderId + ",\"stars\":" + stars
                + (text == null ? "" : ",\"text\":\"" + text + "\"") + "}";
        return mvc.perform(post("/api/reviews").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions reply(String token, long id, String text) throws Exception {
        return mvc.perform(put("/api/manage/reviews/{id}/reply", id).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reply\":\"" + text + "\"}"));
    }

    private static long id(ResultActions created) throws Exception {
        String json = created.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(json.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    private OrderResponse order(String customerId) {
        CreateOrderRequest request = new CreateOrderRequest(OrderType.DELIVERY, null, false, null,
                new DeliveryAddress("Чуй 100", null, null, null, null, null),
                List.of(new CartItem(101L, 2, List.of(), null), new CartItem(201L, 1, List.of(), null)),
                "Айгуль", "+99655580" + String.format("%04d", ++phones), PaymentMethod.CASH, null, null, true);
        Jwt caller = customerId == null ? null : Jwt.withTokenValue("t").header("alg", "none")
                .subject(customerId).claim("role", "CUSTOMER").build();
        return orderService.create(request, UUID.randomUUID().toString(), Lang.ru, caller).order();
    }

    /** Отзыв доступен после завершения доставки. */
    private OrderResponse completedOrder(String customerId) {
        OrderResponse order = order(customerId);
        statusService.markPaid(order.id(), OrderStatusService.SYSTEM);
        for (var venueOrder : order.venueOrders()) {
            statusService.accept(venueOrder.id(), 10, "15");
            statusService.markReady(venueOrder.id(), "15");
            statusService.handOver(venueOrder.id(), "15");
        }
        statusService.delivered(order.id(), "50");
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, order.id()))
                .isEqualTo("COMPLETED");
        return order;
    }
}
