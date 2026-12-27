package kg.foodcity.order.waiter;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.order.kitchen.dto.KitchenTicket;
import kg.foodcity.order.order.dto.StaffOrderResponse;
import kg.foodcity.order.payment.MarkPaidRequest;
import kg.foodcity.order.waiter.dto.Bill;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * API официанта (ТЗ §11, order.yaml тег waiter). Роль WAITER — в SecurityConfig, свой зал — в {@link WaiterService}.
 * Пути разделены по решению владельца 21.12: {@code venue-orders/{id}} — подзаказ, {@code orders/{id}} — заказ.
 */
@RestController
@Tag(name = "waiter", description = "Телефон официанта")
public class WaiterController {

    private final WaiterService waiterService;

    public WaiterController(WaiterService waiterService) {
        this.waiterService = waiterService;
    }

    @Operation(summary = "Готовые к подаче подзаказы своего зала")
    @GetMapping("/api/waiter/ready")
    public List<KitchenTicket> ready(@RequestParam(required = false) Long hall) {
        return waiterService.ready(hall);
    }

    @Operation(summary = "Счёт по столу, разбитый по точкам")
    @GetMapping("/api/waiter/tables/{number}/bill")
    public Bill bill(@PathVariable String number) {
        return waiterService.bill(number);
    }

    @Operation(summary = "«Подано»: READY → HANDED_OVER")
    @PostMapping("/api/waiter/venue-orders/{id}/served")
    public KitchenTicket served(@PathVariable Long id, @AuthenticationPrincipal Jwt waiter) {
        return waiterService.served(id, waiter.getSubject());
    }

    @Operation(summary = "«Оплачено» у стола: CASH, CARD или QR (QR-терминал заведения)")
    @PostMapping("/api/waiter/orders/{id}/mark-paid")
    public StaffOrderResponse markPaid(@PathVariable Long id, @Valid @RequestBody MarkPaidRequest request,
            @AuthenticationPrincipal Jwt waiter) {
        return waiterService.markPaid(id, request.method(), request.cashShiftId(), waiter.getSubject());
    }
}
