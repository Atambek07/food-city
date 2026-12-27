package kg.foodcity.order.visit;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.order.payment.Payment;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Обслуживание столов своего зала (ТЗ v1.0 §6.3): официант (правило /api/visits/** в SecurityConfig). */
@Tag(name = "visits", description = "Обслуживание стола: открыть, счёт, оплата, освободить")
@RestController
public class VisitController {

    private final VisitService visits;

    public VisitController(VisitService visits) {
        this.visits = visits;
    }

    @Operation(summary = "Незакрытые столы моего зала")
    @GetMapping("/api/visits")
    public List<VisitService.VisitSummary> list(@AuthenticationPrincipal Jwt user) {
        return visits.listMyHall(user);
    }

    @Operation(summary = "Открыть стол (только на смене; стол занят → 409)")
    @PostMapping("/api/visits")
    @ResponseStatus(HttpStatus.CREATED)
    public VisitService.VisitDetail open(@Valid @RequestBody VisitService.OpenRequest request,
            @AuthenticationPrincipal Jwt user) {
        return visits.open(request, user);
    }

    @Operation(summary = "Стол: заказы, счёт по точкам, остаток")
    @GetMapping("/api/visits/{id}")
    public VisitService.VisitDetail get(@PathVariable Long id, @AuthenticationPrincipal Jwt user) {
        return visits.get(id, user);
    }

    @Operation(summary = "Гость просит счёт")
    @PostMapping("/api/visits/{id}/request-bill")
    public VisitService.VisitDetail requestBill(@PathVariable Long id, @AuthenticationPrincipal Jwt user) {
        return visits.requestBill(id, user);
    }

    @Operation(summary = "Оплачено: весь стол одним способом (CASH, CARD, QR)")
    @PostMapping("/api/visits/{id}/pay")
    public VisitService.VisitDetail pay(@PathVariable Long id, @RequestBody(required = false) VisitService.PayRequest request,
            @AuthenticationPrincipal Jwt user) {
        return visits.pay(id, request == null || request.method() == null ? Payment.Method.CASH : request.method(),
                request == null ? null : request.cashShiftId(), user);
    }

    @Operation(summary = "Платёж стола: часть или весь остаток, любой способ, сдача с наличных (R4a, Idempotency-Key)")
    @PostMapping("/api/visits/{id}/payments")
    public VisitService.PaymentResult addPayment(@PathVariable Long id, @RequestBody VisitService.PaymentRequest request,
            @org.springframework.web.bind.annotation.RequestHeader(value = "Idempotency-Key", required = false) String key,
            @AuthenticationPrincipal Jwt user) {
        return visits.addPayment(id, request, key, user);
    }

    @Operation(summary = "Гости ушли: оплаченный стол → уборка, стол без заказов → свободен")
    @PostMapping("/api/visits/{id}/release")
    public VisitService.VisitDetail release(@PathVariable Long id, @AuthenticationPrincipal Jwt user) {
        return visits.release(id, user);
    }

    /** Какой курс подать на кухню (1–3). */
    public record FireRequest(Integer course) {
    }

    @Operation(summary = "Подать курс: подзаказы стола этого курса уходят на кухню (R3b)")
    @PostMapping("/api/visits/{id}/fire")
    public VisitService.VisitDetail fire(@PathVariable Long id, @RequestBody FireRequest request,
            @AuthenticationPrincipal Jwt user) {
        return visits.fireCourse(id, request.course() == null ? 0 : request.course(), user);
    }

    public record MoveRequest(String tableQrToken) {
    }

    public record MergeRequest(Long sourceVisitId) {
    }

    @Operation(summary = "Пересадить гостей за другой стол (свободный; занят — 409)")
    @PostMapping("/api/visits/{id}/move")
    public VisitService.VisitDetail move(@PathVariable Long id, @RequestBody MoveRequest request,
            @AuthenticationPrincipal Jwt user) {
        return visits.moveTable(id, request.tableQrToken(), user);
    }

    @Operation(summary = "Объединить столы: заказы стола sourceVisitId — в этот визит, стол-источник освобождается")
    @PostMapping("/api/visits/{id}/merge")
    public VisitService.VisitDetail merge(@PathVariable Long id, @RequestBody MergeRequest request,
            @AuthenticationPrincipal Jwt user) {
        return visits.merge(id, request.sourceVisitId(), user);
    }

    @Operation(summary = "Стол убран → свободен")
    @PostMapping("/api/visits/{id}/cleaned")
    public VisitService.VisitDetail cleaned(@PathVariable Long id, @AuthenticationPrincipal Jwt user) {
        return visits.cleaned(id, user);
    }
}
