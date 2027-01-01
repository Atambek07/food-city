package kg.foodcity.order.history;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kg.foodcity.order.common.PageResponse;
import kg.foodcity.order.order.dto.StaffOrderResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Админка: заказы")
@RestController
@Validated
public class OrderHistoryController {

    private final OrderHistoryService service;

    public OrderHistoryController(OrderHistoryService service) {
        this.service = service;
    }

    /**
     * Админ видит все заказы (точка — необязательный фильтр); менеджер — только свою точку: {@code venueId} обязателен
     * и должен совпасть с точкой из токена. Проверка владельца — в выражении (ЛР 6), роль по пути — SecurityConfig.
     */
    @Operation(operationId = "adminListOrders",
            summary = "Заказы с фильтрами по точке, статусу, типу, каналу, дням, номеру и телефону; свежие сверху")
    @GetMapping("/api/admin/orders")
    @PreAuthorize("hasRole('ADMIN') or (hasRole('VENUE_MANAGER') and @ownershipGuard.isOwnVenue(#filter.venueId()))")
    public PageResponse<StaffOrderResponse> list(@Valid @ModelAttribute OrderFilter filter,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.find(filter, page, size);
    }
}
