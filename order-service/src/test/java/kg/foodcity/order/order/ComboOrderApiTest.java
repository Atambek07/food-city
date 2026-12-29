package kg.foodcity.order.order;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static kg.foodcity.order.order.CoreFixtures.response;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.client.InternalQuoteRequest;
import kg.foodcity.order.order.client.InternalQuoteResponse.QuotedCombo;
import kg.foodcity.order.order.client.InternalQuoteResponse.QuotedItem;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Комбо в заказе (AT-14a): корзина с {@code comboId} уходит в core как есть, core раскладывает комбо на блюда по цехам
 * (цена комбо у первого), order сохраняет их подряд с названием комбо. Сумма = цена комбо × qty + доплаты.
 */
class ComboOrderApiTest extends OrderApiTestBase {

    private static final QuotedCombo COMBO = new QuotedCombo(7L, new LocalizedText("Пицца + суусундук", "Пицца + напиток"));

    @Test
    void comboIsStoredAsDishesWithComboNameAndComboPrice() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(List.of(
                new QuotedItem(0, 201L, 2L, new LocalizedText("Пепперони", "Пепперони"), Station.PIZZA,
                        new BigDecimal("700.00"), 15, List.of(), COMBO),
                new QuotedItem(0, 211L, 2L, new LocalizedText("Кола", "Кола"), null,
                        new BigDecimal("0.00"), 1, List.of(), COMBO)), null));

        create("""
                {"type":"PICKUP","items":[{"comboId":7,"qty":2,"comboItems":[{"dishId":201},{"dishId":211}]}],
                 "customerName":"Айбек","phone":"+996555123442","paymentMethod":"CASH","consent":true}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.total").value("1400.00"))
                .andExpect(jsonPath("$.venueOrders", hasSize(1)))
                .andExpect(jsonPath("$.venueOrders[0].items", hasSize(2)))
                .andExpect(jsonPath("$.venueOrders[0].items[0].station").value("PIZZA"))
                .andExpect(jsonPath("$.venueOrders[0].items[0].qty").value(2))
                .andExpect(jsonPath("$.venueOrders[0].items[0].lineTotal").value("1400.00"))
                .andExpect(jsonPath("$.venueOrders[0].items[0].comboName.ru").value("Пицца + напиток"))
                // Кола без цеха — бар 1 этажа (с собой)
                .andExpect(jsonPath("$.venueOrders[0].items[1].station").value("BAR_1"))
                .andExpect(jsonPath("$.venueOrders[0].items[1].lineTotal").value("0.00"))
                .andExpect(jsonPath("$.venueOrders[0].items[1].comboName.kg").value("Пицца + суусундук"));

        ArgumentCaptor<InternalQuoteRequest> sent = ArgumentCaptor.forClass(InternalQuoteRequest.class);
        verify(coreClient).quote(sent.capture());
        assertThat(sent.getValue().items().getFirst().comboId()).isEqualTo(7L);
        assertThat(sent.getValue().items().getFirst().comboItems()).hasSize(2);
        assertThat(jdbc.queryForList("SELECT combo_name_ru FROM order_item ORDER BY id", String.class))
                .containsExactly("Пицца + напиток", "Пицца + напиток");
    }

    @Test
    void dishAndComboTogetherOrNeitherIs400() throws Exception {
        create("""
                {"type":"PICKUP","items":[{"dishId":201,"comboId":7,"qty":1}],
                 "customerName":"Айбек","phone":"+996555123442","paymentMethod":"CASH","consent":true}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[0].dishXorCombo"));
        create("""
                {"type":"PICKUP","items":[{"qty":1}],
                 "customerName":"Айбек","phone":"+996555123442","paymentMethod":"CASH","consent":true}""")
                .andExpect(status().isBadRequest());
    }

    private ResultActions create(String body) throws Exception {
        return mvc.perform(post("/api/orders").with(jwt().jwt(cashierJwt())).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString()).content(body));
    }
}
