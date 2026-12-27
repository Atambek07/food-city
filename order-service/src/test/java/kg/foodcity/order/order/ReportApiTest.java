package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.order.dto.CartItem;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.OrderResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Отчёты админа (ТЗ §6.13, AT-14b-analytics): считаются только оплаченные заказы, отменённые подзаказы не входят,
 * выручка — по блюдам (сумма подзаказов). Даты — рабочий день заказа {@code business_date}.
 * Данные: A (10.01, 12:30, плов×2 + пицца, оплачен), B (11.01, 18:10, плов + пицца, оплачен, пицца отменена),
 * C (10.01, 12:45, не оплачен), D (01.02, вне периода).
 */
class ReportApiTest extends OrderApiTestBase {

    private static final String ADMIN = TestJwt.access("1", "ADMIN", Map.of());
    private static final String CASHIER = TestJwt.access("50", "CASHIER", Map.of());
    private static final String PERIOD = "?from=2025-01-10&to=2025-01-31";

    @Autowired
    OrderService orderService;

    @Autowired
    OrderStatusService statusService;

    @Autowired
    ObjectMapper objectMapper;

    private int phones;

    @BeforeEach
    void seed() {
        OrderResponse a = order(2, 1, true, "2025-01-10", "2025-01-10T12:30:00+06:00");
        OrderResponse b = order(1, 1, true, "2025-01-11", "2025-01-11T18:10:00+06:00");
        statusService.cancel(b.venueOrders().get(1).id(), "Нет теста", OrderStatusService.SYSTEM);
        order(1, 0, false, "2025-01-10", "2025-01-10T12:45:00+06:00");
        order(1, 0, true, "2025-02-01", "2025-02-01T10:00:00+06:00");
        cooked(a.venueOrders().get(0).id(), 12);
        cooked(a.venueOrders().get(1).id(), 20);
        cooked(b.venueOrders().get(0).id(), 8);
    }

    @Test
    void revenueByDayVenueAndType() throws Exception {
        assertThat(table("revenue", "")).isEqualTo(new Table(List.of("date", "orders", "revenue"), List.of(
                List.of("2025-01-10", "1", "1290.00"), List.of("2025-01-11", "1", "350.00"))));
        assertThat(table("revenue", "&groupBy=venue")).isEqualTo(new Table(List.of("venue", "orders", "revenue"),
                List.of(List.of("KESE Чайкана", "2", "1050.00"), List.of("Tez Tez Pizza", "1", "590.00"))));
        assertThat(table("revenue", "&groupBy=type").rows()).containsExactly(List.of("PICKUP", "2", "1640.00"));
    }

    @Test
    void averageCheckWithTotalRow() throws Exception {
        assertThat(table("average-check", "")).isEqualTo(new Table(List.of("date", "orders", "revenue", "averageCheck"),
                List.of(List.of("2025-01-10", "1", "1290.00", "1290.00"),
                        List.of("2025-01-11", "1", "350.00", "350.00"),
                        List.of("total", "2", "1640.00", "820.00"))));
    }

    @Test
    void topDishesSkipCancelledAndUnpaid() throws Exception {
        assertThat(table("top-dishes", "")).isEqualTo(new Table(List.of("dish", "venue", "qty", "revenue"), List.of(
                List.of("Плов ташкентский", "KESE Чайкана", "3", "1050.00"),
                List.of("Пепперони", "Tez Tez Pizza", "1", "590.00"))));
    }

    @Test
    void cookingTimeByVenue() throws Exception {
        assertThat(table("cooking-time", "")).isEqualTo(new Table(List.of("venue", "orders", "avgMinutes", "maxMinutes"),
                List.of(List.of("KESE Чайкана", "2", "10.0", "12"), List.of("Tez Tez Pizza", "1", "20.0", "20"))));
    }

    @Test
    void hourlyLoadHasAll24HoursInBishkekTime() throws Exception {
        Table load = table("hourly-load", "");
        assertThat(load.columns()).containsExactly("hour", "orders");
        assertThat(load.rows()).hasSize(24);
        assertThat(load.rows().get(12)).containsExactly("12", "2");
        assertThat(load.rows().get(18)).containsExactly("18", "1");
        assertThat(load.rows().get(10)).containsExactly("10", "0");
    }

    /** R4: оплаты по способу и по сотруднику; возвраты вычитаются, онлайн — отдельной строкой, D вне периода. */
    @Test
    void paymentsByMethodAndStaff() throws Exception {
        jdbc.update("""
                insert into payment (order_id, provider, amount, refunded_amount, status, method, paid_by, paid_at, cash_shift_id) values
                (1, 'CASH', 1000, 0, 'PAID', 'CASH', '50', now(), 1),
                (1, 'CASH', 290, 0, 'PAID', 'CARD', '7', now(), null),
                (2, 'CASH', 940, 590, 'PAID', 'CASH', '50', now(), 1),
                (3, 'TRAINING_BANK', 350, 350, 'REFUNDED', 'ONLINE', null, now(), null),
                (4, 'CASH', 350, 0, 'PAID', 'CASH', '50', now(), 1)""");
        assertThat(table("payments", "")).isEqualTo(new Table(List.of("method", "payments", "amount", "refunded", "net"),
                List.of(List.of("CASH", "2", "1940.00", "590.00", "1350.00"), List.of("CARD", "1", "290.00", "0.00", "290.00"),
                        List.of("ONLINE", "1", "350.00", "350.00", "0.00"),
                        List.of("total", "4", "2580.00", "940.00", "1640.00"))));
        assertThat(table("payments", "&groupBy=staff").rows()).containsExactly(
                List.of("Касса 1", "2", "1940.00", "590.00", "1350.00"), List.of("№7", "1", "290.00", "0.00", "290.00"),
                List.of("online", "1", "350.00", "350.00", "0.00"), List.of("total", "4", "2580.00", "940.00", "1640.00"));
        admin(get("/api/admin/reports/payments" + PERIOD + "&groupBy=venue")).andExpect(status().isBadRequest());
    }

    @Test
    void csvByAcceptHeader() throws Exception {
        byte[] body = admin(get("/api/admin/reports/revenue" + PERIOD).accept("text/csv"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        // BOM — чтобы Excel открыл кириллицу в UTF-8
        assertThat(new String(body, StandardCharsets.UTF_8))
                .isEqualTo("﻿date,orders,revenue\r\n2025-01-10,1,1290.00\r\n2025-01-11,1,350.00\r\n");
        String venues = admin(get("/api/admin/reports/revenue" + PERIOD + "&groupBy=venue").accept("text/csv"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(venues).contains("KESE Чайкана,2,1050.00");
    }

    @Test
    void badPeriodOrReportIs400() throws Exception {
        admin(get("/api/admin/reports/revenue?from=2025-02-01&to=2025-01-01")).andExpect(status().isBadRequest());
        admin(get("/api/admin/reports/revenue?from=2024-01-01&to=2025-06-01")).andExpect(status().isBadRequest());
        admin(get("/api/admin/reports/revenue?from=2025-01-01")).andExpect(status().isBadRequest());
        admin(get("/api/admin/reports/unknown" + PERIOD)).andExpect(status().isBadRequest());
        admin(get("/api/admin/reports/revenue" + PERIOD + "&groupBy=hour")).andExpect(status().isBadRequest());
    }

    @Test
    void onlyAdmin() throws Exception {
        mvc.perform(get("/api/admin/reports/revenue" + PERIOD)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/reports/revenue" + PERIOD).header("Authorization", "Bearer " + CASHIER))
                .andExpect(status().isForbidden());
    }

    /** AT-13b: менеджер видит отчёт только своей точки (точка из токена), админ-путь ему закрыт. */
    @Test
    void managerSeesOnlyOwnVenue() throws Exception {
        String kese = TestJwt.access("21", "VENUE_MANAGER", Map.of("venueId", 1L));
        String tez = TestJwt.access("22", "VENUE_MANAGER", Map.of("venueId", 2L));
        assertThat(manager(kese, "revenue", "")).isEqualTo(new Table(List.of("date", "orders", "revenue"), List.of(
                List.of("2025-01-10", "1", "700.00"), List.of("2025-01-11", "1", "350.00"))));
        // у Tez Tez пицца заказа B отменена — остаётся только пицца A
        assertThat(manager(tez, "revenue", "").rows()).containsExactly(List.of("2025-01-10", "1", "590.00"));
        assertThat(manager(kese, "top-dishes", "").rows()).extracting(r -> r.get(1)).containsOnly("KESE Чайкана");
        assertThat(manager(tez, "cooking-time", "").rows()).extracting(r -> r.getFirst()).containsExactly("Tez Tez Pizza");
        long keseHours = manager(kese, "hourly-load", "").rows().stream().mapToLong(r -> Long.parseLong(r.get(1))).sum();
        assertThat(keseHours).as("A, B и неоплаченный C — в каждом есть плов KESE").isEqualTo(3);

        mvc.perform(get("/api/manage/reports/revenue" + PERIOD).header("Authorization", "Bearer " + kese)
                        .accept("text/csv"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("2025-01-10,1,700.00")));
        mvc.perform(get("/api/admin/reports/revenue" + PERIOD).header("Authorization", "Bearer " + kese))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/manage/reports/revenue" + PERIOD).header("Authorization", "Bearer " + CASHIER))
                .andExpect(status().isForbidden());
    }

    private Table manager(String token, String report, String extra) throws Exception {
        String json = mvc.perform(get("/api/manage/reports/" + report + PERIOD + extra)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readValue(json, Table.class);
    }

    record Table(List<String> columns, List<List<String>> rows) {
    }

    private Table table(String report, String extra) throws Exception {
        String json = admin(get("/api/admin/reports/" + report + PERIOD + extra))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readValue(json, Table.class);
    }

    private ResultActions admin(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + ADMIN));
    }

    /** Заказ «с собой» за наличные; дата и время создания переписываются под нужный рабочий день. */
    private OrderResponse order(int plovQty, int pizzaQty, boolean paid, String businessDate, String createdAt) {
        List<CartItem> cart = pizzaQty == 0
                ? List.of(new CartItem(101L, plovQty, List.of(), null))
                : List.of(new CartItem(101L, plovQty, List.of(), null), new CartItem(201L, pizzaQty, List.of(), null));
        when(coreClient.quote(any())).thenReturn(response(
                pizzaQty == 0 ? List.of(plov(0)) : List.of(plov(0), pizza(1)), null));
        CreateOrderRequest request = new CreateOrderRequest(OrderType.PICKUP, null, false, null, null, cart,
                null, null, "Айгуль", "+99655570" + String.format("%04d", ++phones), PaymentMethod.CASH, null, null, true);
        OrderResponse order = orderService.create(request, UUID.randomUUID().toString(), Lang.ru, null).order();
        if (paid) {
            statusService.markPaid(order.id(), OrderStatusService.SYSTEM);
        }
        jdbc.update("update orders set business_date = ?::date, created_at = ?::timestamptz where id = ?",
                businessDate, createdAt, order.id());
        return order;
    }

    private void cooked(long venueOrderId, int minutes) {
        jdbc.update("""
                update venue_order set accepted_at = timestamptz '2025-01-10 12:00+06',
                       ready_at = timestamptz '2025-01-10 12:00+06' + make_interval(mins => ?) where id = ?""",
                minutes, venueOrderId);
    }
}
