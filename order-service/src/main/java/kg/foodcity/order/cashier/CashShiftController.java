package kg.foodcity.order.cashier;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.math.BigDecimal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Кассовая смена кассира (R4b); роль CASHIER — правило {@code /api/cashier/**} в SecurityConfig. */
@RestController
@RequestMapping("/api/cashier/shift")
@Tag(name = "cashier", description = "Касса-оператор")
public class CashShiftController {

    private final CashShiftService service;

    public CashShiftController(CashShiftService service) {
        this.service = service;
    }

    public record OpenRequest(BigDecimal openingFloat) {
    }

    public record MovementRequest(CashMovement.Type type, BigDecimal amount, String reason) {
    }

    public record CloseRequest(BigDecimal counted) {
    }

    @Operation(summary = "Текущая кассовая смена и последние 10")
    @GetMapping
    public CashShiftService.Current mine(@AuthenticationPrincipal Jwt user) {
        return service.mine(user);
    }

    @Operation(summary = "Открыть смену с остатком в кассе (уже открыта → 409)")
    @PostMapping("/open")
    public CashShiftService.ShiftReport open(@RequestBody OpenRequest request, @AuthenticationPrincipal Jwt user) {
        return service.open(user, request.openingFloat());
    }

    @Operation(summary = "Внесение или изъятие наличных с причиной")
    @PostMapping("/movements")
    public CashShiftService.ShiftReport move(@RequestBody MovementRequest request, @AuthenticationPrincipal Jwt user) {
        return service.move(user, request.type(), request.amount(), request.reason());
    }

    @Operation(summary = "Закрыть смену: пересчитанные наличные → расчёт и расхождение")
    @PostMapping("/close")
    public CashShiftService.ShiftReport close(@RequestBody CloseRequest request, @AuthenticationPrincipal Jwt user) {
        return service.close(user, request.counted());
    }
}
