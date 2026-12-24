package kg.foodcity.core.booking;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.core.booking.dto.ZoneRequest;
import kg.foodcity.core.booking.dto.ZoneResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Админка: зоны залов ({@code /api/admin/zones}, роль ADMIN — правило {@code /api/admin/**} в SecurityConfig). */
@RestController
@RequestMapping("/api/admin/zones")
@Tag(name = "Зоны", description = "Зоны для брони целиком (банкет)")
public class ZoneController {

    private final ZoneService zoneService;

    public ZoneController(ZoneService zoneService) {
        this.zoneService = zoneService;
    }

    @Operation(summary = "Зоны")
    @GetMapping
    public List<ZoneResponse> list() {
        return zoneService.findAll();
    }

    @Operation(summary = "Зона")
    @GetMapping("/{id}")
    public ZoneResponse get(@PathVariable Long id) {
        return zoneService.findById(id);
    }

    @Operation(summary = "Создать зону")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ZoneResponse create(@Valid @RequestBody ZoneRequest request) {
        return zoneService.create(request);
    }

    @Operation(summary = "Изменить зону")
    @PutMapping("/{id}")
    public ZoneResponse update(@PathVariable Long id, @Valid @RequestBody ZoneRequest request) {
        return zoneService.update(id, request);
    }

    @Operation(summary = "Удалить зону (есть столы или брони → 409)")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        zoneService.delete(id);
    }
}
