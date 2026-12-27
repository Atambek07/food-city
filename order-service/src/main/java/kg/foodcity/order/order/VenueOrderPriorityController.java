package kg.foodcity.order.order;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import kg.foodcity.order.audit.AuditService;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.security.OwnershipGuard;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Приоритет подзаказа (R3c, ТЗ v1.0 §6.6): «Срочно» ставит официант (только столы своего зала) или администратор.
 */
@Tag(name = "staff")
@RestController
public class VenueOrderPriorityController {

    private final OrderStatusService statusService;
    private final OrderRepository orders;
    private final VenueOrderRepository venueOrders;
    private final OwnershipGuard guard;
    private final AuditService audit;

    public VenueOrderPriorityController(OrderStatusService statusService, OrderRepository orders,
            VenueOrderRepository venueOrders, OwnershipGuard guard, AuditService audit) {
        this.statusService = statusService;
        this.orders = orders;
        this.venueOrders = venueOrders;
        this.guard = guard;
        this.audit = audit;
    }

    public record RushRequest(Boolean rush) {
    }

    public record RushResponse(Long id, boolean rush) {
    }

    @Operation(summary = "«Срочно»: приоритет подзаказа на кухне (официант своего зала, администратор)")
    @PostMapping("/api/staff/venue-orders/{id}/rush")
    @Transactional
    public RushResponse rush(@PathVariable Long id, @RequestBody RushRequest request, @AuthenticationPrincipal Jwt user) {
        if (request.rush() == null) {
            throw new BadRequestException("Укажите rush: true или false");
        }
        if ("WAITER".equals(user.getClaimAsString("role"))) {
            Long orderId = venueOrders.findOrderIdById(id).orElseThrow(() -> new NotFoundException("Подзаказ не найден"));
            guard.checkHall(orders.findHallIdById(orderId).orElse(null));
        }
        VenueOrder venueOrder = statusService.setRush(id, request.rush());
        audit.record("VENUE_ORDER_RUSH", "venue_order", id, Map.of("rush", request.rush()));
        return new RushResponse(id, venueOrder.isRush());
    }
}
