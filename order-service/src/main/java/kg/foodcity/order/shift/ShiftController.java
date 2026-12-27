package kg.foodcity.order.shift;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Смена сотрудника (ТЗ v1.0 §6.4): свою смену ведёт сам сотрудник; список за день — ADMIN. */
@Tag(name = "shifts", description = "Смены и перерывы сотрудников")
@RestController
public class ShiftController {

    private final ShiftService shifts;

    public ShiftController(ShiftService shifts) {
        this.shifts = shifts;
    }

    @Operation(summary = "Моя текущая смена и последние 30")
    @GetMapping("/api/staff/shifts/me")
    public ShiftService.MyShifts mine(@AuthenticationPrincipal Jwt user) {
        return shifts.mine(user);
    }

    @Operation(summary = "Начать смену (уже начата → 409)")
    @PostMapping("/api/staff/shifts/start")
    public ShiftService.ShiftView start(@AuthenticationPrincipal Jwt user) {
        return shifts.start(user);
    }

    public record BreakRequest(Long substituteUserId) {}

    @Operation(summary = "Начать перерыв")
    @PostMapping("/api/staff/shifts/break/start")
    public ShiftService.ShiftView startBreak(@AuthenticationPrincipal Jwt user,
            @RequestBody(required = false) BreakRequest body) {
        return shifts.startBreak(user, body == null ? null : body.substituteUserId());
    }

    @Operation(summary = "Закончить перерыв")
    @PostMapping("/api/staff/shifts/break/end")
    public ShiftService.ShiftView endBreak(@AuthenticationPrincipal Jwt user) {
        return shifts.endBreak(user);
    }

    @Operation(summary = "Закончить смену (есть незакрытые столы → 409)")
    @PostMapping("/api/staff/shifts/end")
    public ShiftService.ShiftView end(@AuthenticationPrincipal Jwt user) {
        return shifts.end(user);
    }

    @Operation(summary = "Смены за день по Бишкеку")
    @GetMapping("/api/admin/shifts")
    public List<ShiftService.ShiftView> forDate(@RequestParam LocalDate date) {
        return shifts.forDate(date);
    }
}
