package kg.foodcity.order.order;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kg.foodcity.order.order.dto.CancelOrderRequest;
import kg.foodcity.order.order.dto.PreorderRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Предзаказ брони (core → order, AT-10b). {@code /internal/**} — по {@code X-Internal-Key} (InternalKeyFilter). */
@RestController
@Tag(name = "internal", description = "Вызовы core-service → order-service (X-Internal-Key)")
public class InternalOrderController {

    /** Ответ {@code PreorderCreated}. */
    public record PreorderCreated(Long orderId, String publicToken, Long paymentId) {
    }

    private final OrderService orderService;

    public InternalOrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @Operation(summary = "Предзаказ к брони: 201 — создан, 200 — повтор с тем же Idempotency-Key")
    @PostMapping("/internal/orders/preorder")
    public ResponseEntity<PreorderCreated> preorder(@Valid @RequestBody PreorderRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        OrderService.CreateResult result = orderService.createPreorder(request, idempotencyKey);
        var order = result.order();
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(new PreorderCreated(order.id(), order.publicToken(), order.paymentId()));
    }

    @Operation(summary = "Отменить предзаказ отменённой брони (неначатые подзаказы; повтор — 204)")
    @PostMapping("/internal/orders/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable Long id, @Valid @RequestBody CancelOrderRequest request) {
        orderService.cancelPreorder(id, request.reason());
    }
}
