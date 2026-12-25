package kg.foodcity.core.combo;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.core.combo.dto.ComboRequest;
import kg.foodcity.core.combo.dto.ComboResponse;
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

/** CRUD {@code /api/manage/combos} (core.yaml, AT-14a). Роль VENUE_MANAGER — SecurityConfig, своя точка — сервис. */
@RestController
@RequestMapping("/api/manage/combos")
@Tag(name = "Комбо", description = "Менеджер точки: комбо из блюд своей точки (фикс. цена, слоты, окно времени)")
public class ComboController {

    private final ComboService comboService;

    public ComboController(ComboService comboService) {
        this.comboService = comboService;
    }

    @Operation(operationId = "listCombos", summary = "Комбо своей точки")
    @GetMapping
    public List<ComboResponse> list() {
        return comboService.findAll();
    }

    @Operation(operationId = "getCombo", summary = "Комбо по id (чужая точка → 403)")
    @GetMapping("/{id}")
    public ComboResponse get(@PathVariable Long id) {
        return comboService.findById(id);
    }

    @Operation(operationId = "createCombo", summary = "Создать комбо (в слотах только блюда своей точки, иначе 400)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ComboResponse create(@Valid @RequestBody ComboRequest request) {
        return comboService.create(request);
    }

    @Operation(operationId = "updateCombo", summary = "Изменить комбо (слоты заменяются целиком)")
    @PutMapping("/{id}")
    public ComboResponse update(@PathVariable Long id, @Valid @RequestBody ComboRequest request) {
        return comboService.update(id, request);
    }

    @Operation(operationId = "deleteCombo", summary = "Удалить комбо")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        comboService.delete(id);
    }
}
