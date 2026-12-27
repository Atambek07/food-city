package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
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

/**
 * R0 (ТЗ v1.0 §3, §6.7, §6.11): официант — основной путь в зале. Флаг {@code guest.qr_ordering.enabled} по умолчанию
 * выключен (V17): гость сам не оформляет заказ за столом, сотрудник — оформляет; кассовый заказ идемпотентен;
 * порог бесплатной доставки 1000 сом (V21, владелец 27.12).
 */
class GuestQrOrderingApiTest extends OrderApiTestBase {

    private static final String CASHIER = TestJwt.access("21", "CASHIER", Map.of());
    private static final String WAITER = TestJwt.access("7", "WAITER", Map.of("hallId", 1L));

    @BeforeEach
    void flagAsAfterMigration() {
        jdbc.update("UPDATE setting SET value = 'false' WHERE key = 'guest.qr_ordering.enabled'");
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), table(1)));
    }

    @Test
    void migrationTurnsGuestQrOrderingOffAndSetsFreeDeliveryFrom1000() {
        assertThat(jdbc.queryForObject("SELECT value FROM setting WHERE key = 'delivery.free_from'", String.class))
                .isEqualTo("1000.00");
    }

    @Test
    void guestCannotOrderAtTableButStillCanTakeAway() throws Exception {
        guest(CreateOrderApiTest.dineIn("CASH", "+996555100001"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Заказ за столом принимает официант"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isZero();

        guest(CreateOrderApiTest.body("PICKUP", "CASH", "+996555100002", "")).andExpect(status().isCreated());
    }

    @Test
    void waiterOrdersAtTableWhenGuestOrderingIsOff() throws Exception {
        mvc.perform(post("/api/orders").header("Authorization", "Bearer " + WAITER)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(CreateOrderApiTest.dineIn("CASH", "+996555100003")))
                .andExpect(status().isCreated());
    }

    @Test
    void guestOrderingAtTableWorksAgainWhenOwnerTurnsFlagOn() throws Exception {
        mvc.perform(get("/api/config")).andExpect(status().isOk()).andExpect(jsonPath("$.guestQrOrdering").value(false));
        jdbc.update("UPDATE setting SET value = 'true' WHERE key = 'guest.qr_ordering.enabled'");

        mvc.perform(get("/api/config")).andExpect(jsonPath("$.guestQrOrdering").value(true));
        guest(CreateOrderApiTest.dineIn("CASH", "+996555100004")).andExpect(status().isCreated());
    }

    @Test
    void cashierRetryWithSameKeyReturnsSameOrder() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = CreateOrderApiTest.body("PICKUP", "CASH", "+996555100005", "");
        long id = idOf(cashier(key, body).andExpect(status().isCreated()));

        cashier(key, body).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isEqualTo(1);
    }

    @Test
    void cashierOrderWithoutKeyIsRejected() throws Exception {
        mvc.perform(post("/api/cashier/orders").header("Authorization", "Bearer " + CASHIER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CreateOrderApiTest.body("PICKUP", "CASH", "+996555100006", "")))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isZero();
    }

    private ResultActions guest(String body) throws Exception {
        return mvc.perform(post("/api/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions cashier(String key, String body) throws Exception {
        return mvc.perform(post("/api/cashier/orders").header("Authorization", "Bearer " + CASHIER)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static long idOf(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }
}
