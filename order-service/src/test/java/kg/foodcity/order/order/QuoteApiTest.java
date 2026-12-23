package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.TABLE_TOKEN;
import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static kg.foodcity.order.order.CoreFixtures.teaWithHoney;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.order.common.error.ServiceUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** {@code POST /api/orders/quote}: JSON по контракту order.yaml, деньги строкой, 400 и 503 в ProblemDetail. */
class QuoteApiTest extends OrderApiTestBase {

    private static final String DINE_IN_CART = """
            {"type":"DINE_IN","tableQrToken":"%s","items":[
              {"dishId":101,"qty":1},{"dishId":201,"qty":1},{"dishId":301,"qty":1,"optionIds":[3011]}]}"""
            .formatted(TABLE_TOKEN);

    @Test
    void quoteReturnsVenuesTotalsAndModifiersInRequestLanguage() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1), teaWithHoney(2)), table(1)));

        mvc.perform(post("/api/orders/quote").contentType(MediaType.APPLICATION_JSON).content(DINE_IN_CART)
                        .header("Accept-Language", "kg"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.venues", hasSize(3)))
                .andExpect(jsonPath("$.venues[0].venueName.ru").value("KESE Чайкана"))
                .andExpect(jsonPath("$.venues[2].items[0].station").value("BAR_1"))
                .andExpect(jsonPath("$.venues[2].items[0].id").isEmpty())
                .andExpect(jsonPath("$.venues[2].items[0].modifiers[0].optionName").value("Бал"))
                .andExpect(jsonPath("$.venues[2].items[0].modifiers[0].priceDelta").value("70.00"))
                .andExpect(jsonPath("$.subtotal").value("1130.00"))
                .andExpect(jsonPath("$.discount").value("0.00"))
                .andExpect(jsonPath("$.deliveryFee").value("0.00"))
                .andExpect(jsonPath("$.total").value("1130.00"))
                .andExpect(jsonPath("$.errors", hasSize(0)));
    }

    @Test
    void itemErrorsComeWith200() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), table(1),
                new FieldError("items[2]", "Блюдо в стоп-листе")));

        mvc.perform(post("/api/orders/quote").contentType(MediaType.APPLICATION_JSON).content(DINE_IN_CART))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors[0].field").value("items[2]"))
                .andExpect(jsonPath("$.total").value("940.00"));
    }

    @Test
    void invalidCartIs400WithoutCallingCore() throws Exception {
        mvc.perform(post("/api/orders/quote").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PICKUP\",\"items\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.errors[0].field").value("items"));
        mvc.perform(post("/api/orders/quote").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DINE_IN\",\"items\":[{\"dishId\":1,\"qty\":1}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("tableQrToken"));
        mvc.perform(post("/api/orders/quote").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PICKUP\",\"items\":[{\"dishId\":1,\"qty\":0}]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(coreClient);
    }

    @Test
    void coreDownIs503() throws Exception {
        when(coreClient.quote(any())).thenThrow(new ServiceUnavailableException("Меню сейчас недоступно"));

        mvc.perform(post("/api/orders/quote").contentType(MediaType.APPLICATION_JSON).content(DINE_IN_CART))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("/problems/service-unavailable"))
                .andExpect(jsonPath("$.title").value("Сервис временно недоступен"));
    }
}
