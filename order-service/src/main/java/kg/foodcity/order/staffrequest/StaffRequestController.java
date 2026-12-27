package kg.foodcity.order.staffrequest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import kg.foodcity.order.staffrequest.StaffRequestService.Colleague;
import kg.foodcity.order.staffrequest.StaffRequestService.CreateRequest;
import kg.foodcity.order.staffrequest.StaffRequestService.RequestView;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Запросы сотрудников и передача стола (R5a); путь {@code /api/staff/**} — персонал смены. */
@Tag(name = "staff")
@RestController
public class StaffRequestController {

    private final StaffRequestService service;

    public StaffRequestController(StaffRequestService service) {
        this.service = service;
    }

    @Operation(summary = "Мои запросы за сутки: от меня, мне и всем в моём зале")
    @GetMapping("/api/staff/requests")
    public List<RequestView> mine(@AuthenticationPrincipal Jwt user) {
        return service.mine(user);
    }

    @Operation(summary = "Создать запрос; HANDOVER — передать свой стол официанту своего зала")
    @PostMapping("/api/staff/requests")
    @ResponseStatus(HttpStatus.CREATED)
    public RequestView create(@RequestBody CreateRequest body, @AuthenticationPrincipal Jwt user) {
        return service.create(body, user);
    }

    @Operation(summary = "Принять передачу стола: ответственный меняется сразу")
    @PostMapping("/api/staff/requests/{id}/accept")
    public RequestView accept(@PathVariable Long id, @AuthenticationPrincipal Jwt user) {
        return service.accept(id, user);
    }

    @Operation(summary = "Отклонить (адресат) или отозвать (отправитель)")
    @PostMapping("/api/staff/requests/{id}/decline")
    public RequestView decline(@PathVariable Long id, @AuthenticationPrincipal Jwt user) {
        return service.decline(id, user);
    }

    @Operation(summary = "Выполнено (не для передачи стола)")
    @PostMapping("/api/staff/requests/{id}/done")
    public RequestView done(@PathVariable Long id, @AuthenticationPrincipal Jwt user) {
        return service.done(id, user);
    }

    @Operation(summary = "Официанты моего зала на смене — кому передать стол")
    @GetMapping("/api/staff/colleagues")
    public List<Colleague> colleagues(@AuthenticationPrincipal Jwt user) {
        return service.colleagues(user);
    }
}
