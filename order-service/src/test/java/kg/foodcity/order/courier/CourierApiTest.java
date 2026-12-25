package kg.foodcity.order.courier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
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
import kg.foodcity.order.TestcontainersConfiguration;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.notify.PushGateway;
import kg.foodcity.order.order.client.CoreClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.telegram.telegrambots.meta.generics.TelegramClient;

/**
 * {@code /api/admin/couriers} (order.yaml) на настоящем PostgreSQL: CRUD админа, фильтр {@code ?active=}, список
 * для кассира, 400 на телефон и имя, 404, 409 для курьера с доставками и ограничения таблицы из V15.
 * Настройка контекста как у API-тестов заказов: core, Telegram и Web Push подменены mock.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CourierApiTest {

    private static final String ADMIN = "Bearer " + TestJwt.access("1", "ADMIN", Map.of());
    private static final String CASHIER = "Bearer " + TestJwt.access("30", "CASHIER", Map.of());
    private static final String URL = "/api/admin/couriers";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CourierService courierService;

    @MockitoBean
    CoreClient coreClient;

    @MockitoBean
    TelegramClient telegramClient;

    @MockitoBean
    PushGateway pushGateway;

    // delivery ссылается на courier (FK), orders — на delivery нет: чистим всё, что тест вставляет сам
    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE courier, orders RESTART IDENTITY CASCADE");
    }

    @Test
    void adminAddsChangesSwitchesOffAndDeletesCourier() throws Exception {
        long id = idOf(send(post(URL), ADMIN, courier("  Азамат  ", "+996555123456", null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Азамат"))
                .andExpect(jsonPath("$.phone").value("+996555123456"))
                .andExpect(jsonPath("$.active").value(true)));

        mvc.perform(get(URL + "/{id}", id).header("Authorization", ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.name").value("Азамат"));

        send(put(URL + "/" + id), ADMIN, courier("Азамат Т.", "+996700000001", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Азамат Т."))
                .andExpect(jsonPath("$.phone").value("+996700000001"))
                .andExpect(jsonPath("$.active").value(false));
        assertThat(jdbc.queryForObject("SELECT active FROM courier WHERE id = ?", Boolean.class, id)).isFalse();

        mvc.perform(delete(URL + "/{id}", id).header("Authorization", ADMIN)).andExpect(status().isNoContent());
        mvc.perform(get(URL + "/{id}", id).header("Authorization", ADMIN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"));
    }

    @Test
    void listIsSortedByNameAndFilteredByActive() throws Exception {
        create("Эрлан", true);
        create("Бакыт", false);
        create("Азамат", true);

        list(ADMIN, "").andExpect(jsonPath("$[*].name", contains("Азамат", "Бакыт", "Эрлан")));
        list(ADMIN, "?active=true").andExpect(jsonPath("$[*].name", contains("Азамат", "Эрлан")));
        list(ADMIN, "?active=false").andExpect(jsonPath("$[*].name", contains("Бакыт")));
    }

    @Test
    void cashierSeesListButCannotChangeDirectory() throws Exception {
        long id = create("Азамат", true);
        create("Бакыт", false);

        list(CASHIER, "?active=true")
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("Азамат"))
                .andExpect(jsonPath("$[0].active").value(true));
        // без параметра — как у админа (решение Атамбека): экран кассы сам передаёт ?active=true
        list(CASHIER, "").andExpect(jsonPath("$", hasSize(2)));

        send(post(URL), CASHIER, courier("Новый", "+996555000000", true)).andExpect(forbidden());
        send(put(URL + "/" + id), CASHIER, courier("Чужое имя", "+996555000000", false)).andExpect(forbidden());
        mvc.perform(delete(URL + "/{id}", id).header("Authorization", CASHIER)).andExpect(forbidden());
        mvc.perform(get(URL + "/{id}", id).header("Authorization", CASHIER)).andExpect(forbidden());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM courier", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT name FROM courier WHERE id = ?", String.class, id)).isEqualTo("Азамат");
    }

    @ParameterizedTest
    @ValueSource(strings = {"COOK", "VENUE_MANAGER", "WAITER", "CUSTOMER"})
    void otherRolesGet403(String role) throws Exception {
        String token = "Bearer " + TestJwt.access("40", role, Map.of("venueId", 1L));
        mvc.perform(get(URL).header("Authorization", token)).andExpect(forbidden());
        send(post(URL), token, courier("Азамат", "+996555123456", true)).andExpect(forbidden());
    }

    @Test
    void withoutTokenIs401() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(courier("Азамат", "+996555123456", true)))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"+99655512345", "+9965551234567", "0555123456", "996555123456", "+7701123456",
            "+996 555 123 456", "+996abcdefghi", ""})
    void phoneNotInKyrgyzFormatIs400(String phone) throws Exception {
        long id = create("Азамат", true);

        send(post(URL), ADMIN, courier("Бакыт", phone, true)).andExpect(fieldError("phone"));
        send(put(URL + "/" + id), ADMIN, courier("Азамат", phone, true)).andExpect(fieldError("phone"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM courier", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT phone FROM courier WHERE id = ?", String.class, id))
                .isEqualTo("+996555123456");
    }

    @Test
    void missingPhoneIs400() throws Exception {
        send(post(URL), ADMIN, """
                {"name":"Азамат"}""")
                .andExpect(fieldError("phone"))
                .andExpect(jsonPath("$.errors[0].message").value("Укажите телефон курьера"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void blankNameIs400(String name) throws Exception {
        send(post(URL), ADMIN, courier(name, "+996555123456", true))
                .andExpect(fieldError("name"))
                .andExpect(jsonPath("$.errors[0].message").value("Укажите имя курьера"));
    }

    @Test
    void nameLongerThan100Is400AndExactly100IsFine() throws Exception {
        send(post(URL), ADMIN, courier("А".repeat(101), "+996555123456", true))
                .andExpect(fieldError("name"))
                .andExpect(jsonPath("$.errors[0].message").value("Имя — не длиннее 100 символов"));
        send(post(URL), ADMIN, courier("А".repeat(100), "+996555123456", true)).andExpect(status().isCreated());
    }

    @Test
    void samePhoneForTwoCouriersIsAllowed() throws Exception {
        send(post(URL), ADMIN, courier("Азамат", "+996555123456", true)).andExpect(status().isCreated());
        send(post(URL), ADMIN, courier("Бакыт", "+996555123456", true)).andExpect(status().isCreated());
    }

    @Test
    void unknownCourierIs404() throws Exception {
        mvc.perform(get(URL + "/999").header("Authorization", ADMIN)).andExpect(status().isNotFound());
        send(put(URL + "/999"), ADMIN, courier("Азамат", "+996555123456", true)).andExpect(status().isNotFound());
        mvc.perform(delete(URL + "/999").header("Authorization", ADMIN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Курьер не найден"));
    }

    @Test
    void badActiveParameterIs400() throws Exception {
        mvc.perform(get(URL + "?active=maybe").header("Authorization", ADMIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"));
    }

    @Test
    void courierWhoDeliveredIs409OnDeleteAndStaysButCanBeSwitchedOff() throws Exception {
        long id = create("Азамат", true);
        long other = create("Бакыт", true);
        deliveryBy(id);

        mvc.perform(delete(URL + "/{id}", id).header("Authorization", ADMIN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/conflict"))
                .andExpect(jsonPath("$.detail").value("Курьер уже возил доставки — выключите его (active = false)"));
        mvc.perform(get(URL + "/{id}", id).header("Authorization", ADMIN)).andExpect(status().isOk());

        send(put(URL + "/" + id), ADMIN, courier("Азамат", "+996555123456", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        // доставка чужого курьера удалению не мешает
        mvc.perform(delete(URL + "/{id}", other).header("Authorization", ADMIN)).andExpect(status().isNoContent());
    }

    @Test
    void getActiveCourierForAssignment() throws Exception {
        long active = create("Азамат", true);
        long inactive = create("Бакыт", false);

        assertThat(courierService.getActiveCourier(active).name()).isEqualTo("Азамат");
        assertThatThrownBy(() -> courierService.getActiveCourier(inactive))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Курьер выключен, назначить нельзя");
    }

    @Test
    void tableRejectsBadPhoneAndUnknownCourierInDelivery() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO courier (name, phone) VALUES ('Азамат', '0555123456')"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("courier_phone_ck");
        assertThatThrownBy(() -> deliveryBy(999L))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("delivery_courier_fk");
        // по умолчанию новый курьер включён
        jdbc.update("INSERT INTO courier (name, phone) VALUES ('Азамат', '+996555123456')");
        assertThat(jdbc.queryForObject("SELECT active FROM courier", Boolean.class)).isTrue();
    }

    @Test
    void operationIdsMatchContract() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/admin/couriers'].get.operationId").value("adminListCouriers"))
                .andExpect(jsonPath("$.paths['/api/admin/couriers'].post.operationId").value("adminCreateCourier"))
                .andExpect(jsonPath("$.paths['/api/admin/couriers/{id}'].get.operationId").value("adminGetCourier"))
                .andExpect(jsonPath("$.paths['/api/admin/couriers/{id}'].put.operationId").value("adminUpdateCourier"))
                .andExpect(jsonPath("$.paths['/api/admin/couriers/{id}'].delete.operationId")
                        .value("adminDeleteCourier"));
    }

    // ───────────── помощники ─────────────

    private long create(String name, boolean active) throws Exception {
        return idOf(send(post(URL), ADMIN, courier(name, "+996555123456", active)).andExpect(status().isCreated()));
    }

    private ResultActions list(String token, String query) throws Exception {
        return mvc.perform(get(URL + query).header("Authorization", token)).andExpect(status().isOk());
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        return mvc.perform(request.header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Заказ с доставкой этим курьером — прямо в БД: назначать курьера через API будет AT-08. */
    private void deliveryBy(long courierId) {
        Long orderId = jdbc.queryForObject("""
                INSERT INTO orders (number, business_date, public_token, customer_name, phone, type, status,
                                    payment_method, payment_status, subtotal, total, lang, consent_at)
                VALUES ((SELECT coalesce(max(number), 0) + 1 FROM orders), CURRENT_DATE, md5(random()::text), 'Гость', '+996555000001',
                        'DELIVERY', 'OUT_FOR_DELIVERY', 'CASH', 'UNPAID', 500.00, 500.00, 'ru', now())
                RETURNING id""", Long.class);
        jdbc.update("INSERT INTO delivery (order_id, address, courier_id) VALUES (?, 'ул. Токтогула, 1', ?)",
                orderId, courierId);
    }

    private static String courier(String name, String phone, Boolean active) {
        return "{\"name\":\"" + name + "\",\"phone\":\"" + phone + "\""
                + (active == null ? "" : ",\"active\":" + active) + "}";
    }

    private static long idOf(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    private static ResultMatcher forbidden() {
        return result -> {
            status().isForbidden().match(result);
            jsonPath("$.type").value("/problems/forbidden").match(result);
        };
    }

    private static ResultMatcher fieldError(String field) {
        return result -> {
            status().isBadRequest().match(result);
            jsonPath("$.type").value("/problems/validation").match(result);
            jsonPath("$.errors", hasSize(1)).match(result);
            jsonPath("$.errors[0].field").value(field).match(result);
        };
    }
}
