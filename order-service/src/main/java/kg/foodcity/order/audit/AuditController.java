package kg.foodcity.order.audit;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Чтение журнала действий (ADMIN, правило /api/admin/** в SecurityConfig). Изменения и удаления нет. */
@Tag(name = "audit", description = "Журнал действий сотрудников")
@RestController
public class AuditController {

    private final AuditService audit;

    public AuditController(AuditService audit) {
        this.audit = audit;
    }

    @Operation(summary = "Журнал действий: свежие сверху, до 200 записей")
    @GetMapping("/api/admin/audit")
    public List<AuditService.Entry> list(@RequestParam(required = false) String entity,
            @RequestParam(required = false) String entityId,
            @RequestParam(required = false) String actorId,
            @RequestParam(defaultValue = "100") int limit) {
        return audit.find(entity, entityId, actorId, limit);
    }
}
