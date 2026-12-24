package kg.foodcity.core.booking;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kg.foodcity.core.booking.dto.DepositPaidRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** order → core: депозит брони оплачен (architecture.md §4 вызов 6). Ключ X-Internal-Key — InternalKeyFilter. */
@RestController
@Tag(name = "internal", description = "Вызовы order-service")
public class InternalReservationController {

    private final ReservationService reservationService;

    public InternalReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @Operation(summary = "Депозит оплачен: AWAITING_DEPOSIT → PENDING (повтор — 204 без изменений)")
    @PostMapping("/internal/reservations/{id}/deposit-paid")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void depositPaid(@PathVariable Long id, @Valid @RequestBody DepositPaidRequest request) {
        reservationService.depositPaid(id, request.paymentId());
    }
}
