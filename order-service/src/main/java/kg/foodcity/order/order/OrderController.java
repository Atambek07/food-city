package kg.foodcity.order.order;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kg.foodcity.order.order.dto.QuoteRequest;
import kg.foodcity.order.order.dto.QuoteResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Заказ гостя (ТЗ §11, docs/openapi/order.yaml, тег orders). Вход без JWT: гость; с JWT CUSTOMER заказ
 * привязывается к аккаунту. Контроллер тонкий, вся логика — в сервисах.
 */
@RestController
@Tag(name = "orders", description = "Корзина, оформление, статус заказа гостя")
public class OrderController {

    private final QuoteService quoteService;

    public OrderController(QuoteService quoteService) {
        this.quoteService = quoteService;
    }

    @Operation(summary = "Расчёт корзины на сервере")
    @PostMapping("/api/orders/quote")
    public QuoteResponse quote(@Valid @RequestBody QuoteRequest request,
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return QuoteResponse.from(quoteService.quote(request), Lang.fromHeader(acceptLanguage));
    }
}
