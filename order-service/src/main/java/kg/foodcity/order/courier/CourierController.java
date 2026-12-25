package kg.foodcity.order.courier;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.order.courier.dto.CourierRequest;
import kg.foodcity.order.courier.dto.CourierResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Справочник курьеров (order.yaml {@code /api/admin/couriers}). Роли — в SecurityConfig: список — ADMIN и CASHIER
 * (кассир выбирает курьера для доставки), всё остальное — только ADMIN.
 */
@RestController
@RequestMapping("/api/admin/couriers")
@Tag(name = "admin", description = "Администратор")
public class CourierController {

    private final CourierService courierService;

    public CourierController(CourierService courierService) {
        this.courierService = courierService;
    }

    @Operation(operationId = "adminListCouriers", summary = "Курьеры (?active=true — только включённые)")
    @GetMapping
    public List<CourierResponse> list(@RequestParam(required = false) Boolean active) {
        return courierService.list(active);
    }

    @Operation(operationId = "adminCreateCourier", summary = "Добавить курьера")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CourierResponse create(@Valid @RequestBody CourierRequest request) {
        return courierService.create(request);
    }

    @Operation(operationId = "adminGetCourier", summary = "Курьер")
    @GetMapping("/{id}")
    public CourierResponse get(@PathVariable Long id) {
        return courierService.get(id);
    }

    @Operation(operationId = "adminUpdateCourier", summary = "Изменить курьера")
    @PutMapping("/{id}")
    public CourierResponse update(@PathVariable Long id, @Valid @RequestBody CourierRequest request) {
        return courierService.update(id, request);
    }

    @Operation(operationId = "adminDeleteCourier", summary = "Удалить курьера (возил доставки — 409, выключите его)")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        courierService.delete(id);
    }
}
