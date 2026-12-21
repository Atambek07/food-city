package kg.foodcity.core.venue;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.core.venue.dto.VenueRequest;
import kg.foodcity.core.venue.dto.VenueResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP-вход для точек (ТЗ §11, docs/openapi/core.yaml): {@code GET /api/venues} для гостя и
 * {@code /api/admin/venues} для админа. Удаления нет: точку закрывают флагом «временно закрыто» (PUT).
 * Контроллер тонкий: принял DTO → один вызов сервиса → вернул DTO. Ошибки ловит GlobalExceptionHandler.
 */
@RestController
@Tag(name = "Точки", description = "Точки фуд-холла")
public class VenueController {

    private final VenueService venueService;

    public VenueController(VenueService venueService) {
        this.venueService = venueService;
    }

    /** Гость: все точки, включая «временно закрытые»: они видны, но заказы не принимают (ТЗ §6.1). */
    @Operation(summary = "Список точек для главной (в порядке sort_order)")
    @GetMapping("/api/venues")
    public List<VenueResponse> list() {
        return venueService.findAll();
    }

    /** Админ: тот же список; отдельный путь, чтобы в AT-02 закрыть его ролью ADMIN, а гостевой оставить открытым. */
    @Operation(summary = "Админка: все точки")
    @GetMapping("/api/admin/venues")
    public List<VenueResponse> adminList() {
        return venueService.findAll();
    }

    @Operation(summary = "Админка: точка по id")
    @GetMapping("/api/admin/venues/{id}")
    public VenueResponse get(@PathVariable Long id) {
        return venueService.findById(id);
    }

    @Operation(summary = "Админка: создать точку")
    @PostMapping("/api/admin/venues")
    @ResponseStatus(HttpStatus.CREATED)
    public VenueResponse create(@Valid @RequestBody VenueRequest request) {
        return venueService.create(request);
    }

    @Operation(summary = "Админка: изменить точку")
    @PutMapping("/api/admin/venues/{id}")
    public VenueResponse update(@PathVariable Long id, @Valid @RequestBody VenueRequest request) {
        return venueService.update(id, request);
    }
}
