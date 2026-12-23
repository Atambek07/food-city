package kg.foodcity.core.booking;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import kg.foodcity.core.booking.dto.CancelRequest;
import kg.foodcity.core.booking.dto.ReservationResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Брони у кассира-оператора (ТЗ §6.12, вкладка «Брони»): роли CASHIER и ADMIN (SecurityConfig). */
@RestController
@RequestMapping("/api/cashier/reservations")
@Tag(name = "Касса: брони", description = "Брони на день, подтверждение, «Гости пришли», отмена, неявка")
public class CashierReservationController {

    private final ReservationService reservationService;

    public CashierReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @Operation(summary = "Брони на день (по времени начала)")
    @GetMapping
    public List<ReservationResponse> forDay(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate date) {
        return reservationService.findForDay(date);
    }

    @Operation(summary = "Подтвердить: PENDING → CONFIRMED")
    @PostMapping("/{id}/confirm")
    public ReservationResponse confirm(@PathVariable Long id) {
        return reservationService.confirm(id);
    }

    @Operation(summary = "Гости пришли: CONFIRMED → SEATED")
    @PostMapping("/{id}/seat")
    public ReservationResponse seat(@PathVariable Long id) {
        return reservationService.seat(id);
    }

    @Operation(summary = "Отменить или отклонить с причиной → CANCELLED")
    @PostMapping("/{id}/cancel")
    public ReservationResponse cancel(@PathVariable Long id, @Valid @RequestBody CancelRequest request) {
        return reservationService.cancelByStaff(id, request.reason());
    }

    @Operation(summary = "Неявка вручную: CONFIRMED → NO_SHOW (после начала брони)")
    @PostMapping("/{id}/no-show")
    public ReservationResponse noShow(@PathVariable Long id) {
        return reservationService.noShow(id);
    }
}
