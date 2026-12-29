package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.TABLE_TOKEN;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import kg.foodcity.order.TestJwt;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Заказ без телефона (ТЗ §5 С7 «заказы без телефона», баг AT-07-fix): кассир и официант оформляют за гостя без
 * телефона; гость сам — только с телефоном. Без телефона нет лимита «1 неоплаченный на телефон» (его нечем считать).
 */
class OrderWithoutPhoneApiTest extends OrderApiTestBase {

    private static final String CASHIER = TestJwt.access("50", "CASHIER", Map.of());
    private static final String WAITER = TestJwt.access("60", "WAITER", Map.of("hallId", 1L));
    private static final String PICKUP = """
            {"type":"PICKUP","items":[{"dishId":101,"qty":1}],"customerName":"Гость",
             "paymentMethod":"CASH","consent":true}""";

    @Test
    void cashierCreatesOrdersWithoutPhoneAndNoPhoneLimit() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), null));

        cashier(PICKUP).andExpect(status().isCreated()).andExpect(jsonPath("$.phone").doesNotExist());
        // второй неоплаченный без телефона — лимит «на телефон» не срабатывает
        cashier(PICKUP).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders WHERE phone IS NULL", Integer.class)).isEqualTo(2);
    }

    @Test
    void waiterCreatesTableOrderWithoutPhone() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), table(1)));

        mvc.perform(post("/api/orders").header("Authorization", "Bearer " + WAITER)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"DINE_IN","tableQrToken":"%s","items":[{"dishId":101,"qty":1}],
                                 "customerName":"Стол 1-07","paymentMethod":"CASH","consent":true}""".formatted(TABLE_TOKEN)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.phone").doesNotExist());
    }

    @Test
    void guestStillNeedsPhone() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), null));

        mvc.perform(post("/api/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(PICKUP.replace("PICKUP", "DELIVERY")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("phone"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isZero();
    }

    private ResultActions cashier(String body) throws Exception {
        return mvc.perform(post("/api/cashier/orders").header("Authorization", "Bearer " + CASHIER).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
