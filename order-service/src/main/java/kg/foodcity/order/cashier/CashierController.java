package kg.foodcity.order.cashier;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import kg.foodcity.order.kitchen.dto.CancelRequest;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.StaffOrderResponse;
import kg.foodcity.order.payment.MarkPaidRequest;
import kg.foodcity.order.payment.Payment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * API кассы (ТЗ §11, order.yaml тег cashier). Роль CASHIER — в SecurityConfig; кассир видит все заказы (ТЗ §4).
 * Контроллер заказ не загружает: это делает {@link CashierService} под блокировкой.
 */
@RestController
@Validated
@RequestMapping("/api/cashier/orders")
@Tag(name = "cashier", description = "Касса-оператор")
public class CashierController {

    private final CashierService cashierService;

    public CashierController(CashierService cashierService) {
        this.cashierService = cashierService;
    }

    @Operation(summary = "Поиск по номеру и телефону; без q — незавершённые заказы")
    @GetMapping
    public List<StaffOrderResponse> search(
            @RequestParam(required = false) @Size(max = 20) String q) {
        return cashierService.search(q);
    }

    @Operation(summary = "Заказ за гостя (оплата на месте, сразу на кухню); 201 — создан, 200 — повтор Idempotency-Key")
    @PostMapping
    public ResponseEntity<StaffOrderResponse> create(@Valid @RequestBody CreateOrderRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage,
            @AuthenticationPrincipal Jwt cashier) {
        CashierService.Created result = cashierService.create(request, idempotencyKey, Lang.fromHeader(acceptLanguage), cashier);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.order());
    }

    @Operation(summary = "Отметить оплату на кассе (по умолчанию наличные)")
    @PostMapping("/{id}/mark-paid")
    public StaffOrderResponse markPaid(@PathVariable Long id,
            @Valid @RequestBody(required = false) MarkPaidRequest request, @AuthenticationPrincipal Jwt cashier) {
        Payment.Method method = request == null ? Payment.Method.CASH : request.method();
        return cashierService.markPaid(id, method, cashier.getSubject());
    }

    @Operation(summary = "Возврат: отменить невыданные подзаказы и вернуть деньги")
    @PostMapping("/{id}/refund")
    public StaffOrderResponse refund(@PathVariable Long id,
            @Valid @RequestBody(required = false) CancelRequest request, @AuthenticationPrincipal Jwt cashier) {
        return cashierService.refund(id, request == null ? null : request.reason(), cashier.getSubject());
    }

    @Operation(summary = "Отменить неоплаченный заказ с причиной")
    @PostMapping("/{id}/cancel")
    public StaffOrderResponse cancel(@PathVariable Long id, @Valid @RequestBody CancelRequest request,
            @AuthenticationPrincipal Jwt cashier) {
        return cashierService.cancel(id, request.reason(), cashier.getSubject());
    }

    /** Тело назначения курьера (order.yaml {@code AssignCourierRequest}). */
    public record AssignCourierRequest(@jakarta.validation.constraints.NotNull(message = "Укажите курьера") Long courierId) {
    }

    @Operation(operationId = "cashierAssignCourier",
            summary = "Назначить курьера: READY_FOR_DELIVERY → OUT_FOR_DELIVERY (наличные — без оплаты, AT-00 №13)")
    @PostMapping("/{id}/assign-courier")
    public StaffOrderResponse assignCourier(@PathVariable Long id, @Valid @RequestBody AssignCourierRequest request,
            @AuthenticationPrincipal Jwt cashier) {
        return cashierService.assignCourier(id, request.courierId(), cashier.getSubject());
    }

    @Operation(operationId = "cashierDelivered", summary = "«Доставлено»: OUT_FOR_DELIVERY → COMPLETED (наличные — после оплаты)")
    @PostMapping("/{id}/delivered")
    public StaffOrderResponse delivered(@PathVariable Long id, @AuthenticationPrincipal Jwt cashier) {
        return cashierService.delivered(id, cashier.getSubject());
    }
}
