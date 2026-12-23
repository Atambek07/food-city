package kg.foodcity.core.hall;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.core.hall.dto.HallRequest;
import kg.foodcity.core.hall.dto.HallResponse;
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

/**
 * HTTP-вход для залов (контракт BK-03): CRUD {@code /api/admin/halls}, только ADMIN — это правило уже есть
 * в SecurityConfig для всего {@code /api/admin/**}.
 * Контроллер тонкий: принял DTO → один вызов сервиса → вернул DTO. Ошибки ловит GlobalExceptionHandler.
 */
@RestController
@RequestMapping("/api/admin/halls")
@Tag(name = "Залы", description = "Админка: залы (этажи) фуд-холла")
public class HallController {

    private final HallService hallService;

    public HallController(HallService hallService) {
        this.hallService = hallService;
    }

    @Operation(summary = "Все залы (по этажам)")
    @GetMapping
    public List<HallResponse> list() {
        return hallService.findAll();
    }

    @Operation(summary = "Зал по id")
    @GetMapping("/{id}")
    public HallResponse get(@PathVariable Long id) {
        return hallService.findById(id);
    }

    @Operation(summary = "Создать зал")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public HallResponse create(@Valid @RequestBody HallRequest request) {
        return hallService.create(request);
    }

    @Operation(summary = "Изменить зал")
    @PutMapping("/{id}")
    public HallResponse update(@PathVariable Long id, @Valid @RequestBody HallRequest request) {
        return hallService.update(id, request);
    }

    @Operation(summary = "Удалить зал (есть столы или официанты → 409)")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        hallService.delete(id);
    }
}
