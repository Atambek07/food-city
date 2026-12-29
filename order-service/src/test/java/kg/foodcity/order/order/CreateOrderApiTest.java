package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.TABLE_TOKEN;
import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static kg.foodcity.order.order.CoreFixtures.teaWithHoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.order.order.client.InternalQuoteResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * {@code POST /api/orders} и {@code GET /api/orders/{token}} целиком: HTTP → сервис → PostgreSQL. Правила ТЗ §6.3–6.4:
 * разбивка по точкам, снимок KG/RU (ADR 0005), номер F-NNNN, секретный токен, Idempotency-Key, лимиты неоплаченных.
 */
class CreateOrderApiTest extends OrderApiTestBase {

    private static final String ITEMS = "[{\"dishId\":101,\"qty\":1},{\"dishId\":201,\"qty\":1},"
            + "{\"dishId\":301,\"qty\":1,\"optionIds\":[3011]}]";

    @BeforeEach
    void coreAnswersC1() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1), teaWithHoney(2)), table(1)));
    }

    @Test
    void cashDineInOrderIsSplitByVenueAndGoesToKitchen() throws Exception {
        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555123442"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.number").value("F-0001"))
                .andExpect(jsonPath("$.publicToken", matchesPattern("^[A-Za-z0-9_-]{32}$")))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.paymentStatus").value("UNPAID"))
                .andExpect(jsonPath("$.paymentId").isEmpty())
                .andExpect(jsonPath("$.phone").value("+996 *** ** 42"))
                .andExpect(jsonPath("$.tableNumber").value("1-07"))
                .andExpect(jsonPath("$.serveToTable").value(true))
                .andExpect(jsonPath("$.lang").value("ru"))
                .andExpect(jsonPath("$.total").value("1130.00"))
                .andExpect(jsonPath("$.venueOrders", hasSize(3)))
                .andExpect(jsonPath("$.venueOrders[*].status", everyItem(is("NEW"))))
                .andExpect(jsonPath("$.venueOrders[0].venueName.kg").value("KESE Чайканасы"))
                .andExpect(jsonPath("$.venueOrders[1].subtotal").value("590.00"))
                .andExpect(jsonPath("$.venueOrders[2].items[0].id").isNumber())
                .andExpect(jsonPath("$.venueOrders[2].items[0].station").value("BAR_1"))
                .andExpect(jsonPath("$.venueOrders[2].items[0].modifiers[0].optionName").value("Мёд"));

        Map<String, Object> order = jdbc.queryForMap("SELECT * FROM orders");
        assertThat(order.get("hall_id")).isEqualTo(1L);
        assertThat(order.get("phone")).isEqualTo("+996555123442");
        assertThat(order.get("consent_at")).isNotNull();
        assertThat(jdbc.queryForList("SELECT name_kg || '/' || name_ru FROM order_item ORDER BY id", String.class))
                .containsExactly("Ташкент палоосу/Плов ташкентский", "Пепперони/Пепперони",
                        "Пайдалуу чайы/Чай «Пайдалуу»");
        assertThat(jdbc.queryForMap("SELECT * FROM order_item_mod"))
                .containsEntry("group_name_kg", "Чайга кошумчалар").containsEntry("option_name_ru", "Мёд");
        assertThat(jdbc.queryForList("SELECT to_status FROM status_history ORDER BY id", String.class))
                .containsExactly("ACTIVE", "NEW", "NEW", "NEW");
        assertThat(jdbc.queryForObject("SELECT changed_by FROM status_history LIMIT 1", String.class))
                .isEqualTo("GUEST");
    }

    @Test
    void onlineOrderWaitsForPayment() throws Exception {
        create(UUID.randomUUID().toString(), dineIn("ONLINE", "+996555000001"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"))
                .andExpect(jsonPath("$.venueOrders[0].status").value("AWAITING_PAYMENT"));
    }

    @Test
    void onlyDeliveryForGuestAndCustomer() throws Exception {
        for (String type : List.of("PICKUP", "PREORDER")) {
            String request = body(type, "CASH", "+996555000029", "");
            create(UUID.randomUUID().toString(), request).andExpect(status().isForbidden());
            create(UUID.randomUUID().toString(), request, jwt().jwt(j -> j.subject("42").claim("role", "CUSTOMER")))
                    .andExpect(status().isForbidden());
        }
        String delivery = body("DELIVERY", "ONLINE", "+996555000030", ",\"delivery\":{\"address\":\"Чуй 100\"}");
        create(UUID.randomUUID().toString(), delivery).andExpect(status().isCreated());
        create(UUID.randomUUID().toString(), delivery, jwt().jwt(j -> j.subject("42").claim("role", "CUSTOMER")))
                .andExpect(status().isCreated());
        String key = UUID.randomUUID().toString();
        String pickup = body("PICKUP", "CASH", "+996555000029", "");
        create(key, pickup, jwt().jwt(cashierJwt())).andExpect(status().isCreated());
        create(key, pickup).andExpect(status().isForbidden());
    }

    @Test
    void deliveryMinimumIsInclusive() throws Exception {
        String delivery = body("DELIVERY", "CASH", "+996555000031", ",\"delivery\":{\"address\":\"Чуй 100\"}",
                "[{\"dishId\":1,\"qty\":1}]");
        when(coreClient.quote(any())).thenReturn(
                response(List.of(CoreFixtures.item(0, 1, 1, "a", "a", Station.HOT, "999.99", 5)), null),
                response(List.of(CoreFixtures.item(0, 1, 1, "a", "a", Station.HOT, "1000.00", 5)), null));
        create(UUID.randomUUID().toString(), delivery).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("subtotal"));
        create(UUID.randomUUID().toString(), delivery).andExpect(status().isCreated())
                .andExpect(jsonPath("$.total").value("1000.00"));
    }

    @Test
    void cashPreorderWaitsForItsTime() throws Exception {
        String at = java.time.OffsetDateTime.now().plusHours(3).withNano(0).toString();
        create(UUID.randomUUID().toString(), body("PREORDER", "CASH", "+996555000002",
                ",\"scheduledAt\":\"" + at + "\""), jwt().jwt(cashierJwt()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.serveToTable").value(false))
                .andExpect(jsonPath("$.scheduledAt").isNotEmpty())
                .andExpect(jsonPath("$.venueOrders[0].status").value("SCHEDULED"));
    }

    @Test
    void deliveryKeepsAddressAndFeeFromSettings() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), null));

        create(UUID.randomUUID().toString(), body("DELIVERY", "ONLINE", "+996555000003",
                ",\"delivery\":{\"address\":\"Чуй 100\",\"apartment\":\"12\"}",
                "[{\"dishId\":101,\"qty\":3}]"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.deliveryFee").value("0.00"))
                .andExpect(jsonPath("$.total").value("1050.00"))
                .andExpect(jsonPath("$.delivery").exists())
                .andExpect(jsonPath("$.delivery.address").doesNotExist())
                .andExpect(jsonPath("$.delivery.apartment").doesNotExist())
                .andExpect(jsonPath("$.venueOrders[0].items[0].qty").value(3));
        assertThat(jdbc.queryForObject("SELECT address FROM delivery", String.class)).isEqualTo("Чуй 100");
    }

    @Test
    void sameKeyAndBodyReturnsSameOrderWithoutSecondCoreCall() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = dineIn("ONLINE", "+996555000004");
        long id = idOf(create(key, body).andExpect(status().isCreated()));

        create(key, body).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));

        verify(coreClient, times(1)).quote(any());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isEqualTo(1);
    }

    @Test
    void sameKeyWithOtherBodyIs409() throws Exception {
        String key = UUID.randomUUID().toString();
        create(key, dineIn("ONLINE", "+996555000005")).andExpect(status().isCreated());

        create(key, dineIn("ONLINE", "+996555000006"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/conflict"));
    }

    @Test
    void idempotencyKeyIsRequiredUuid() throws Exception {
        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(dineIn("CASH", "+996555000007")))
                .andExpect(status().isBadRequest());
        create("not-a-uuid", dineIn("CASH", "+996555000007")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isZero();
    }

    @Test
    void guestFieldsAreValidated() throws Exception {
        create(UUID.randomUUID().toString(), dineIn("CASH", "0555123456"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("phone"));
        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555123456").replace("\"consent\":true",
                "\"consent\":false"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("consent"));
        verifyNoInteractions(coreClient);
    }

    @Test
    void cartErrorsAt400AndNothingIsSaved() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), table(1),
                new FieldError("items[2]", "Блюдо в стоп-листе")));

        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555000008"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[2]"))
                .andExpect(jsonPath("$.errors[0].message").value("Блюдо в стоп-листе"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isZero();
    }

    @Test
    void customerTokenLinksOrderToAccount() throws Exception {
        create(UUID.randomUUID().toString(), dineIn("ONLINE", "+996555000009"),
                jwt().jwt(j -> j.subject("42").claim("role", "CUSTOMER")))
                .andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT customer_id FROM orders", Long.class)).isEqualTo(42L);
        assertThat(jdbc.queryForObject("SELECT changed_by FROM status_history LIMIT 1", String.class))
                .isEqualTo("42");
    }

    @Test
    void onlyOneUnpaidCashOrderPerPhoneFromSettings() throws Exception {
        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555000010")).andExpect(status().isCreated());
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1), teaWithHoney(2)), table(2)));

        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555000010"))
                .andExpect(status().isConflict());
        // онлайн-оплата лимит не трогает: заказ отменится сам, если не оплатить
        create(UUID.randomUUID().toString(), dineIn("ONLINE", "+996555000010")).andExpect(status().isCreated());
    }

    @Test
    void onlyOneUnpaidCashOrderPerTableButNotForWaiter() throws Exception {
        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555000011")).andExpect(status().isCreated());

        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555000012")).andExpect(status().isConflict());
        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555000012"),
                jwt().jwt(j -> j.subject("7").claim("role", "WAITER").claim("hallId", 1L)))
                .andExpect(status().isCreated());
    }

    @Test
    void sameTableNumberInDifferentHallsIsDifferentTable() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)),
                new InternalQuoteResponse.QuotedTable(7L, "07", 1L, 1)));
        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555000021")).andExpect(status().isCreated());

        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)),
                new InternalQuoteResponse.QuotedTable(8L, "07", 2L, 2)));
        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555000022")).andExpect(status().isCreated());
    }

    @Test
    void guestAndCustomerDoNotGetWaiterPrivileges() throws Exception {
        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555000023")).andExpect(status().isCreated());

        // лимит стола снимает только роль WAITER: клиент с JWT и гость без токена его не обходят
        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555000024"),
                jwt().jwt(j -> j.subject("42").claim("role", "CUSTOMER")))
                .andExpect(status().isConflict());
        create(UUID.randomUUID().toString(), dineIn("CASH", "+996555000025")).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isEqualTo(1);
    }

    @Test
    void tooBigSumIs400NotServerError() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(
                List.of(CoreFixtures.item(0, 1, 1, "a", "a", Station.HOT, "99999999.00", 5)), null));

        create(UUID.randomUUID().toString(), body("PICKUP", "ONLINE", "+996555000026", "",
                "[{\"dishId\":1,\"qty\":2}]"), jwt().jwt(cashierJwt()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Сумма заказа слишком большая"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isZero();
    }

    @Test
    void publicLinkHidesPersonalData() throws Exception {
        String token = JsonPath.read(create(UUID.randomUUID().toString(), body("DELIVERY", "ONLINE",
                        "+996555000077", ",\"delivery\":{\"address\":\"Чуй 100\",\"apartment\":\"12\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.publicToken");

        mvc.perform(get("/api/orders/{token}", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("DELIVERY"))
                .andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"))
                .andExpect(jsonPath("$.phone").value("+996 *** ** 77"))
                .andExpect(jsonPath("$.customerName").doesNotExist())
                .andExpect(jsonPath("$.delivery.address").doesNotExist())
                .andExpect(jsonPath("$.delivery.apartment").doesNotExist())
                .andExpect(content().string(not(containsString("Айгуль"))))
                .andExpect(content().string(not(containsString("Чуй 100"))))
                .andExpect(content().string(not(containsString("555000077"))));
    }

    @Test
    void waiterCreatesOnlyDineIn() throws Exception {
        create(UUID.randomUUID().toString(), body("PICKUP", "CASH", "+996555000013", ""),
                jwt().jwt(j -> j.subject("7").claim("role", "WAITER").claim("hallId", 1L)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void orderIsReadBySecretTokenFromSnapshotWithoutCore() throws Exception {
        String token = JsonPath.read(create(UUID.randomUUID().toString(), dineIn("CASH", "+996555000014"))
                .andReturn().getResponse().getContentAsString(), "$.publicToken");
        clearInvocations(coreClient);

        mvc.perform(get("/api/orders/{token}", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.number").value("F-0001"))
                .andExpect(jsonPath("$.phone").value("+996 *** ** 14"))
                .andExpect(jsonPath("$.venueOrders[0].items[0].name.ru").value("Плов ташкентский"))
                .andExpect(jsonPath("$.venueOrders[0].items[0].unitPrice").value("350.00"));
        verifyNoInteractions(coreClient);

        mvc.perform(get("/api/orders/{token}", "A".repeat(32)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"));
    }

    private ResultActions create(String key, String body,
            org.springframework.test.web.servlet.request.RequestPostProcessor... auth) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", key).content(body);
        for (var a : auth) {
            request.with(a);
        }
        return mvc.perform(request);
    }

    private static long idOf(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    static String dineIn(String payment, String phone) {
        return body("DINE_IN", payment, phone, ",\"tableQrToken\":\"" + TABLE_TOKEN + "\"");
    }

    static String body(String type, String payment, String phone, String extra) {
        return body(type, payment, phone, extra, ITEMS);
    }

    static String body(String type, String payment, String phone, String extra, String items) {
        return """
                {"type":"%s","items":%s,"customerName":"Айгуль","phone":"%s","paymentMethod":"%s",
                 "consent":true%s}""".formatted(type, items, phone, payment, extra);
    }
}
