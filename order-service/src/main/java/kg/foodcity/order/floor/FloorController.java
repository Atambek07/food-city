package kg.foodcity.order.floor;

import io.swagger.v3.oas.annotations.Operation;
import kg.foodcity.order.floor.FloorService.FloorTable;
import kg.foodcity.order.floor.FloorService.FloorView;
import kg.foodcity.order.floor.FloorService.Reassign;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** «Зал» администратора (R6). Доступ — роль ADMIN (правило {@code /api/admin/**}). */
@RestController
public class FloorController {

    private final FloorService service;

    public FloorController(FloorService service) {
        this.service = service;
    }

    @Operation(summary = "Столы зала, официанты, предупреждения, запросы и поручения за сутки")
    @GetMapping("/api/admin/floor")
    public FloorView overview(@RequestParam Long hallId, @AuthenticationPrincipal Jwt user) {
        return service.overview(hallId, user);
    }

    @Operation(summary = "Переназначить стол официанту зала на смене (сразу, в журнал)")
    @PostMapping("/api/admin/visits/{id}/waiter")
    public FloorTable reassign(@PathVariable Long id, @RequestBody Reassign body, @AuthenticationPrincipal Jwt user) {
        return service.reassign(id, body, user);
    }
}
