package kg.foodcity.order.order;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.order.common.i18n.ErrorTexts;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.OrderResponse;
import kg.foodcity.order.order.dto.QuoteRequest;
import kg.foodcity.order.order.dto.QuoteResponse;
import kg.foodcity.order.order.dto.StaffOrderResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Заказ гостя (ТЗ §11, docs/openapi/order.yaml, тег orders). Вход без JWT: гость; с JWT CUSTOMER заказ
 * привязывается к аккаунту, WAITER оформляет за гостя у стола. Контроллер тонкий, вся логика — в сервисах.
 */
@RestController
@Tag(name = "orders", description = "Корзина, оформление, статус заказа гостя")
public class OrderController {

    private final QuoteService quoteService;
    private final OrderService orderService;
    private final ErrorTexts texts;

    public OrderController(QuoteService quoteService, OrderService orderService, ErrorTexts texts) {
        this.quoteService = quoteService;
        this.orderService = orderService;
        this.texts = texts;
    }

    @Operation(summary = "Расчёт корзины на сервере")
    @PostMapping("/api/orders/quote")
    public QuoteResponse quote(@Valid @RequestBody QuoteRequest request,
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        QuoteResponse r = QuoteResponse.from(quoteService.quote(request), Lang.fromHeader(acceptLanguage));
        // ошибки корзины гостю — в ответе 200, мимо GlobalExceptionHandler: переводим здесь
        return new QuoteResponse(r.venues(), r.subtotal(), r.deliveryFee(), r.total(), r.errors().stream()
                .map(e -> new FieldError(e.field(), texts.localize(e.message()))).toList());
    }

    @Operation(summary = "Оформить заказ (201 — создан, 200 — повтор с тем же Idempotency-Key)")
    @PostMapping("/api/orders")
    public ResponseEntity<OrderResponse> create(@Valid @RequestBody CreateOrderRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage,
            @AuthenticationPrincipal Jwt caller) {
        OrderService.CreateResult result =
                orderService.create(request, idempotencyKey, Lang.fromHeader(acceptLanguage), caller);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.order());
    }

    @Operation(summary = "Заказ по секретной ссылке /o/{token}")
    @GetMapping("/api/orders/{token}")
    public OrderResponse get(@PathVariable String token) {
        return orderService.getByToken(token);
    }

    @Operation(summary = "Мои заказы (клиент со входом): последние 50, новые сверху")
    @GetMapping("/api/me/orders")
    public List<StaffOrderResponse> mine(@AuthenticationPrincipal Jwt caller) {
        return orderService.listMine(caller);
    }

    @Operation(summary = "Гость отменяет заказ (пока кухня не приняла)")
    @PostMapping("/api/orders/{token}/cancel")
    public OrderResponse cancel(@PathVariable String token) {
        return orderService.cancelByGuest(token);
    }
}
