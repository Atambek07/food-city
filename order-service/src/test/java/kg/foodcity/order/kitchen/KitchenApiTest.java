package kg.foodcity.order.kitchen;

import static kg.foodcity.order.order.CoreFixtures.TABLE_TOKEN;
import static kg.foodcity.order.order.CoreFixtures.item;
import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static kg.foodcity.order.order.CoreFixtures.teaWithHoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.TestcontainersConfiguration;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.OrderService;
import kg.foodcity.order.order.OrderType;
import kg.foodcity.order.order.PaymentMethod;
import kg.foodcity.order.order.Station;
import kg.foodcity.order.order.client.CoreClient;
import kg.foodcity.order.order.client.InternalQuoteResponse.QuotedItem;
import kg.foodcity.order.order.dto.CartItem;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.DeliveryAddress;
import kg.foodcity.order.order.dto.OrderResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * API кухни на настоящей БД с настоящими JWT. Точки как в CoreFixtures: KESE = 1, Tez Tez = 2, Напитки = 3.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class KitchenApiTest {

    private static final AtomicInteger PHONES = new AtomicInteger();
    private static final long KESE = 1;
    private static final long TEZ_TEZ = 2;
    private static final long DRINKS = 3;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    OrderService orderService;

    @MockitoBean
    CoreClient coreClient;

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE orders, order_counter RESTART IDENTITY CASCADE");
    }

    @Test
    void tezTezCookDoesNotSeeOrChangeKeseOrders() throws Exception {
        OrderResponse order = create(OrderType.DINE_IN, PaymentMethod.CASH, 1, plov(0), pizza(1));
        long kese = order.venueOrders().get(0).id();

        mvc.perform(as(get("/api/kitchen/orders"), TEZ_TEZ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].venueId").value(TEZ_TEZ));
        mvc.perform(json(as(post("/api/kitchen/orders/" + kese + "/accept"), TEZ_TEZ), "{\"etaMinutes\":10}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("/problems/forbidden"));
        mvc.perform(as(post("/api/kitchen/orders/" + kese + "/ready"), TEZ_TEZ)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/kitchen/orders/" + kese + "/handed"), TEZ_TEZ)).andExpect(status().isForbidden());
        mvc.perform(json(as(post("/api/kitchen/orders/" + kese + "/cancel"), TEZ_TEZ), "{\"reason\":\"чужой\"}"))
                .andExpect(status().isForbidden());

        assertThat(statusOf(kese)).isEqualTo("NEW");
    }

    @Test
    void cookTakesVenueOrderFromNewToHandedOver() throws Exception {
        long kese = create(OrderType.DINE_IN, PaymentMethod.CASH, 1, plov(0), pizza(1)).venueOrders().get(0).id();

        mvc.perform(as(get("/api/kitchen/orders"), KESE))
                .andExpect(jsonPath("$[0].status").value("NEW"))
                .andExpect(jsonPath("$[0].suggestedEtaMinutes").value(10))
                .andExpect(jsonPath("$[0].orderNumber").value("F-0001"))
                .andExpect(jsonPath("$[0].orderType").value("DINE_IN"))
                .andExpect(jsonPath("$[0].tableNumber").value("1-07"))
                .andExpect(jsonPath("$[0].paymentStatus").value("UNPAID"))
                .andExpect(jsonPath("$[0].items", hasSize(1)));
        mvc.perform(json(as(post("/api/kitchen/orders/" + kese + "/accept"), KESE), "{\"etaMinutes\":12}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COOKING"))
                .andExpect(jsonPath("$.etaMinutes").value(12))
                .andExpect(jsonPath("$.acceptedAt", notNullValue()));
        mvc.perform(as(post("/api/kitchen/orders/" + kese + "/ready"), KESE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.items[0].readyAt", notNullValue()));
        mvc.perform(as(post("/api/kitchen/orders/" + kese + "/handed"), KESE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("HANDED_OVER"));

        assertThat(jdbc.queryForList("SELECT to_status || '@' || changed_by FROM status_history"
                + " WHERE venue_order_id = ? AND from_status IS NOT NULL ORDER BY id", String.class, kese))
                .containsExactly("COOKING@15", "READY@15", "HANDED_OVER@15");
        mvc.perform(as(get("/api/kitchen/orders"), KESE)).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(as(get("/api/kitchen/orders?status=HANDED_OVER"), KESE)).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void validationNotFoundAndForbiddenTransitions() throws Exception {
        long kese = create(OrderType.DINE_IN, PaymentMethod.CASH, 1, plov(0)).venueOrders().get(0).id();
        String accept = "/api/kitchen/orders/" + kese + "/accept";

        mvc.perform(json(as(post(accept), KESE), "{\"etaMinutes\":0}")).andExpect(status().isBadRequest());
        mvc.perform(json(as(post(accept), KESE), "{\"etaMinutes\":241}")).andExpect(status().isBadRequest());
        mvc.perform(json(as(post(accept), KESE), "{}")).andExpect(status().isBadRequest());
        mvc.perform(json(as(post("/api/kitchen/orders/" + kese + "/cancel"), KESE), "{\"reason\":\"  \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/kitchen/orders?station=OVEN"), KESE)).andExpect(status().isBadRequest());
        mvc.perform(json(as(post("/api/kitchen/orders/999999/accept"), KESE), "{\"etaMinutes\":5}"))
                .andExpect(status().isNotFound());
        mvc.perform(as(post("/api/kitchen/orders/" + kese + "/ready"), KESE)).andExpect(status().isConflict());
        mvc.perform(json(as(post(accept), KESE), "{\"etaMinutes\":5}")).andExpect(status().isOk());
        mvc.perform(json(as(post(accept), KESE), "{\"etaMinutes\":5}")).andExpect(status().isConflict());
    }

    @Test
    void cancelKeepsReason() throws Exception {
        long pizzaId = create(OrderType.DINE_IN, PaymentMethod.CASH, 1, plov(0), pizza(1)).venueOrders().get(1).id();

        mvc.perform(json(as(post("/api/kitchen/orders/" + pizzaId + "/cancel"), TEZ_TEZ),
                        "{\"reason\":\"Закончилось тесто\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(jdbc.queryForObject("SELECT cancel_reason FROM venue_order WHERE id = ?", String.class, pizzaId))
                .isEqualTo("Закончилось тесто");
    }

    @Test
    void stationTabletMarksOnlyItsItemsAndVenueOrderIsReadyWhenAllAre() throws Exception {
        QuotedItem salad = item(1, 102, 1, "Салат", "Салат", Station.COLD, "200.00", 5);
        long kese = create(OrderType.DINE_IN, PaymentMethod.CASH, 1, plov(0), salad).venueOrders().get(0).id();
        String ready = "/api/kitchen/orders/" + kese + "/ready";

        mvc.perform(as(get("/api/kitchen/orders?station=COLD"), KESE))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].items", hasSize(1)))
                .andExpect(jsonPath("$[0].items[0].station").value("COLD"));
        mvc.perform(as(get("/api/kitchen/orders?station=GRILL"), KESE)).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(as(post(ready + "?station=HOT"), KESE)).andExpect(status().isConflict());
        mvc.perform(json(as(post("/api/kitchen/orders/" + kese + "/accept"), KESE), "{\"etaMinutes\":10}"));

        mvc.perform(as(post(ready + "?station=HOT"), KESE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COOKING"))
                .andExpect(jsonPath("$.items[0].readyAt", notNullValue()))
                .andExpect(jsonPath("$.items[1].readyAt", nullValue()));
        mvc.perform(as(post(ready + "?station=PIZZA"), KESE)).andExpect(status().isBadRequest());
        mvc.perform(as(post(ready + "?station=COLD"), KESE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.readyAt", notNullValue()));
    }

    @Test
    void drinksGoToBarOfTableFloorAndDeliveryToFirstFloorBar() throws Exception {
        create(OrderType.DINE_IN, PaymentMethod.CASH, 2, teaWithHoney(0));
        create(OrderType.DELIVERY, PaymentMethod.CASH, 0, teaWithHoney(0));

        mvc.perform(as(get("/api/kitchen/orders?station=BAR_2"), DRINKS))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].tableNumber").value("2-07"));
        mvc.perform(as(get("/api/kitchen/orders?station=BAR_1"), DRINKS))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].orderType").value("DELIVERY"));
        mvc.perform(as(get("/api/kitchen/orders?station=BAR_3"), DRINKS)).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(as(get("/api/kitchen/orders"), DRINKS)).andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void unpaidOnlineOrderIsHiddenFromKitchen() throws Exception {
        create(OrderType.DINE_IN, PaymentMethod.ONLINE, 1, plov(0));

        mvc.perform(as(get("/api/kitchen/orders"), KESE)).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(as(get("/api/kitchen/orders?status=AWAITING_PAYMENT"), KESE)).andExpect(status().isBadRequest());
    }

    @Test
    void unpaidPickupCannotBeHandedOver() throws Exception {
        long kese = create(OrderType.PICKUP, PaymentMethod.CASH, 0, plov(0)).venueOrders().get(0).id();
        mvc.perform(json(as(post("/api/kitchen/orders/" + kese + "/accept"), KESE), "{\"etaMinutes\":10}"));
        mvc.perform(as(post("/api/kitchen/orders/" + kese + "/ready"), KESE));

        mvc.perform(as(post("/api/kitchen/orders/" + kese + "/handed"), KESE)).andExpect(status().isConflict());
    }

    @Test
    void otherRolesAndStaffWithoutVenueAreForbidden() throws Exception {
        String noVenue = TestJwt.access("15", "COOK", Map.of());
        mvc.perform(get("/api/kitchen/orders").header("Authorization", "Bearer " + noVenue))
                .andExpect(status().isForbidden());
        String waiter = TestJwt.access("7", "WAITER", Map.of("hallId", 1L));
        mvc.perform(get("/api/kitchen/orders").header("Authorization", "Bearer " + waiter))
                .andExpect(status().isForbidden());
        String manager = TestJwt.access("3", "VENUE_MANAGER", Map.of("venueId", KESE));
        mvc.perform(get("/api/kitchen/orders").header("Authorization", "Bearer " + manager))
                .andExpect(status().isOk());
    }

    /** Заказ из позиций core-ответа; {@code floor} — этаж стола (0 — без стола). */
    private OrderResponse create(OrderType type, PaymentMethod payment, int floor, QuotedItem... items) {
        when(coreClient.quote(any())).thenReturn(response(List.of(items), floor > 0 ? table(floor) : null));
        List<CartItem> cart = java.util.Arrays.stream(items)
                // доставка — от минимальной суммы ⚠ delivery.min_total, поэтому по 3 штуки
                .map(i -> new CartItem(i.dishId(), type == OrderType.DELIVERY ? 3 : 1, List.of(), null)).toList();
        var request = new CreateOrderRequest(type, type == OrderType.DINE_IN ? TABLE_TOKEN : null, true, null,
                type == OrderType.DELIVERY ? new DeliveryAddress("Чуй 100", null, null, null, null, null) : null,
                cart, null, null, "Айгуль", "+996555500" + String.format("%03d", PHONES.incrementAndGet()), payment,
                null, null, true);
        return orderService.create(request, UUID.randomUUID().toString(), Lang.ru, null).order();
    }

    private String statusOf(long venueOrderId) {
        return jdbc.queryForObject("SELECT status FROM venue_order WHERE id = ?", String.class, venueOrderId);
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, long venueId) {
        return request.header("Authorization", "Bearer " + TestJwt.access("15", "COOK", Map.of("venueId", venueId)));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
