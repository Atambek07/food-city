package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kg.foodcity.order.TestJwt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Доставка (ТЗ §6.5, С4, §10; AT-08): все подзаказы готовы → кассир назначает активного курьера → «В пути» (гость видит
 * имя и телефон курьера) → «Доставлено». Наличные — курьера можно отправить без оплаты, «Доставлено» — только после
 * «Оплачено» (решение AT-00 №13). Сохранённые адреса клиента.
 */
class DeliveryApiTest extends OrderApiTestBase {

    private static final String CASHIER = TestJwt.access("50", "CASHIER", Map.of());
    private static final String ADDRESS = ",\"delivery\":{\"address\":\"Чуй 100\",\"entrance\":\"2\",\"apartment\":\"12\"}";

    /** Настоящий справочник BK-09: активный и выключенный курьер; несуществующий id — для 404. */
    long active;
    long inactive;
    long missing;

    @BeforeEach
    void coreAndCourier() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), null));
        jdbc.update("DELETE FROM courier");
        active = jdbc.queryForObject("INSERT INTO courier (name, phone, active) VALUES ('Бакыт', '+996555777777', true) "
                + "RETURNING id", Long.class);
        inactive = jdbc.queryForObject("INSERT INTO courier (name, phone, active) VALUES ('Нурлан', '+996555888888', false) "
                + "RETURNING id", Long.class);
        missing = inactive + 1000;
    }

    @Test
    void cashDeliveryGoesOutUnpaidAndIsDeliveredOnlyAfterPayment() throws Exception {
        long id = create("CASH", null);
        String token = jdbc.queryForObject("SELECT public_token FROM orders WHERE id = ?", String.class, id);

        // кухня ещё готовит — курьера назначить нельзя
        cashier("/assign-courier", id, courier(active)).andExpect(status().isConflict());
        allReady(id);

        cashier("/assign-courier", id, courier(active))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OUT_FOR_DELIVERY"))
                .andExpect(jsonPath("$.venueOrders[0].status").value("HANDED_OVER"))
                .andExpect(jsonPath("$.delivery.courier.name").value("Бакыт"))
                .andExpect(jsonPath("$.delivery.sentAt").isNotEmpty());
        // гость видит курьера, но не адрес
        mvc.perform(get("/api/orders/" + token))
                .andExpect(jsonPath("$.delivery.courier.phone").value("+996555777777"))
                .andExpect(jsonPath("$.delivery.address").doesNotExist());
        // повтор назначения — 409
        cashier("/assign-courier", id, courier(active)).andExpect(status().isConflict());

        // «Доставлено» до оплаты — 409, после «Оплачено» — COMPLETED
        cashier("/delivered", id, null).andExpect(status().isConflict());
        cashier("/mark-paid", id, null).andExpect(status().isOk());
        cashier("/delivered", id, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.delivery.deliveredAt").isNotEmpty());
        cashier("/delivered", id, null).andExpect(status().isConflict());
        assertThat(jdbc.queryForList("SELECT to_status FROM status_history WHERE order_id = ? AND venue_order_id IS NULL "
                + "ORDER BY id", String.class, id)).containsSubsequence("OUT_FOR_DELIVERY", "COMPLETED");
    }

    @Test
    void onlineUnpaidIsNotSentAndCourierMustBeActive() throws Exception {
        long online = create("ONLINE", null);
        // онлайн-заказ ждёт оплаты: подзаказы ещё не на кухне, ставим готовность вручную, как после оплаты
        allReady(online);
        cashier("/assign-courier", online, courier(active))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Заказ не оплачен: онлайн-заказ отправляют только после оплаты"));

        long cash = create("CASH", null);
        allReady(cash);
        cashier("/assign-courier", cash, courier(inactive)).andExpect(status().isConflict());
        cashier("/assign-courier", cash, courier(missing)).andExpect(status().isNotFound());
        cashier("/assign-courier", cash, "{}").andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, cash))
                .isEqualTo("READY_FOR_DELIVERY");
    }

    @Test
    void notDeliveryAndOtherRolesAreRejected() throws Exception {
        String pickup = mvc.perform(post("/api/orders").with(jwt().jwt(cashierJwt())).contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(CreateOrderApiTest.body("PICKUP", "CASH", "+996555000009", "", "[{\"dishId\":101,\"qty\":1}]")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(pickup, "$.id")).longValue();
        cashier("/assign-courier", id, courier(active))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Это не доставка: курьера назначают только на доставку"));
        mvc.perform(post("/api/cashier/orders/" + id + "/delivered")
                        .header("Authorization", "Bearer " + TestJwt.access("60", "WAITER", Map.of("hallId", 1L))))
                .andExpect(status().isForbidden());
    }

    @Test
    void customerAddressesAreRememberedWithoutDuplicatesNewestFirst() throws Exception {
        RequestPostProcessor customer = jwt().jwt(j -> j.subject("42").claim("role", "CUSTOMER"));
        create("ONLINE", customer);
        create("ONLINE", customer, ",\"delivery\":{\"address\":\"Манаса 40\"}");
        // тот же адрес ещё раз — не дубль, а наверх
        create("ONLINE", customer);
        create("ONLINE", null, ",\"delivery\":{\"address\":\"Гость без входа 1\"}");

        mvc.perform(get("/api/me/addresses").header("Authorization", "Bearer " + TestJwt.access("42", "CUSTOMER", Map.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].address").value("Чуй 100"))
                .andExpect(jsonPath("$[0].entrance").value("2"))
                .andExpect(jsonPath("$[1].address").value("Манаса 40"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM saved_address", Integer.class)).isEqualTo(2);

        // удалить можно только свой адрес: чужой id — 404, как несуществующий
        String me = "Bearer " + TestJwt.access("42", "CUSTOMER", Map.of());
        long manasa = jdbc.queryForObject("SELECT id FROM saved_address WHERE address = 'Манаса 40'", Long.class);
        mvc.perform(delete("/api/me/addresses/" + manasa).header("Authorization", "Bearer " + TestJwt.access("43", "CUSTOMER", Map.of())))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/me/addresses/" + manasa).header("Authorization", me)).andExpect(status().isNoContent());
        mvc.perform(delete("/api/me/addresses/" + manasa).header("Authorization", me)).andExpect(status().isNotFound());
        mvc.perform(get("/api/me/addresses").header("Authorization", me))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].address").value("Чуй 100"));
    }

    private long create(String payment, RequestPostProcessor as) throws Exception {
        return create(payment, as, ADDRESS);
    }

    private long create(String payment, RequestPostProcessor as, String address) throws Exception {
        // разные телефоны: лимит «1 неоплаченный на телефон» здесь не проверяем
        String phone = "+99655510" + String.format("%04d", (int) (Math.random() * 10000));
        MockHttpServletRequestBuilder request = post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content(CreateOrderApiTest.body("DELIVERY", payment, phone, address, "[{\"dishId\":101,\"qty\":3}]"));
        if (as != null) {
            request.with(as);
        }
        String body = mvc.perform(request).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    /** Кухни приготовили всё (переходы кухни проверяет KitchenApiTest): подзаказы READY, заказ READY_FOR_DELIVERY. */
    private void allReady(long orderId) {
        jdbc.update("UPDATE venue_order SET status = 'READY' WHERE order_id = ?", orderId);
        jdbc.update("UPDATE orders SET status = 'READY_FOR_DELIVERY' WHERE id = ?", orderId);
    }

    private static String courier(long id) {
        return "{\"courierId\":" + id + "}";
    }

    private ResultActions cashier(String action, long id, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/cashier/orders/" + id + action)
                .header("Authorization", "Bearer " + CASHIER);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }
}
