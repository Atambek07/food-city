package kg.foodcity.order.cashier;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Открытые кассы для официанта (R4b-2): куда он относит наличные гостя. Роли — правило {@code /api/staff/**}. */
@RestController
@Tag(name = "cashier", description = "Касса-оператор")
public class CashRegisterController {

    private final CashShiftService service;

    public CashRegisterController(CashShiftService service) {
        this.service = service;
    }

    @Operation(summary = "Открытые кассы (кассовые смены) — выбрать, куда отнести наличные")
    @GetMapping("/api/staff/cash-registers")
    public List<CashShiftService.OpenRegister> open() {
        return service.openRegisters();
    }
}
