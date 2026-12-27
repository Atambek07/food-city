package kg.foodcity.order.assignment;

import java.util.List;
import kg.foodcity.order.shift.ShiftService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AssignmentController {
    private final AssignmentService service;
    private final AssignmentRepository assignments;

    public AssignmentController(AssignmentService service, AssignmentRepository assignments) {
        this.service = service;
        this.assignments = assignments;
    }

    public record Selection(List<String> tables) {}

    @GetMapping("/api/admin/assignments")
    public List<AssignmentService.Waiter> hall(@RequestParam long hallId) {
        return service.hall(hallId);
    }

    @PutMapping("/api/admin/assignments/{shiftId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void replace(@PathVariable long shiftId, @RequestBody Selection selection, @AuthenticationPrincipal Jwt jwt) {
        service.replace(shiftId, selection.tables(), ShiftService.userId(jwt));
    }

    @GetMapping("/api/staff/assignments/me")
    public List<String> mine(@AuthenticationPrincipal Jwt jwt) {
        return assignments.mine(ShiftService.userId(jwt));
    }
}
