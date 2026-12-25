package kg.foodcity.core.modifier;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.core.dish.dto.AvailabilityRequest;
import kg.foodcity.core.modifier.dto.ModifierOptionRequest;
import kg.foodcity.core.modifier.dto.ModifierOptionResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP-вход для вариантов модификаторов (контракт BK-05): CRUD {@code /api/manage/modifier-options};
 * стоп-лист варианта (BK-07). Роль VENUE_MANAGER проверяет SecurityConfig по пути {@code /api/manage/**}
 * (стоп-лист — ещё и COOK), «своя точка» — сервис.
 */
@RestController
@RequestMapping("/api/manage/modifier-options")
@Tag(name = "Модификаторы: варианты", description = "Менеджер точки: варианты групп с доплатой и стоп-листом")
public class ModifierOptionController {

    private final ModifierOptionService optionService;

    public ModifierOptionController(ModifierOptionService optionService) {
        this.optionService = optionService;
    }

    @Operation(operationId = "listModifierOptions",
            summary = "Варианты группы (чужая группа → 403, нет такой группы → пустой список)")
    @GetMapping
    public List<ModifierOptionResponse> list(@RequestParam Long groupId) {
        return optionService.findAllByGroup(groupId);
    }

    @Operation(operationId = "getModifierOption", summary = "Вариант по id (чужая точка → 403)")
    @GetMapping("/{id}")
    public ModifierOptionResponse get(@PathVariable Long id) {
        return optionService.findById(id);
    }

    @Operation(operationId = "createModifierOption", summary = "Создать вариант в группе своей точки (доплата ≥ 0)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ModifierOptionResponse create(@Valid @RequestBody ModifierOptionRequest request) {
        return optionService.create(request);
    }

    @Operation(operationId = "updateModifierOption",
            summary = "Изменить вариант (в том числе available = false — стоп-лист варианта)")
    @PutMapping("/{id}")
    public ModifierOptionResponse update(@PathVariable Long id, @Valid @RequestBody ModifierOptionRequest request) {
        return optionService.update(id, request);
    }

    @Operation(operationId = "setModifierOptionAvailability",
            summary = "Стоп-лист варианта: повар или менеджер своей точки (available=false — на стоп)",
            responses = {
                @ApiResponse(responseCode = "200", description = "Новое состояние"),
                @ApiResponse(responseCode = "400", description = "Нет поля available"),
                @ApiResponse(responseCode = "403", description = "Другая роль или вариант другой точки"),
                @ApiResponse(responseCode = "404", description = "Варианта нет")
            })
    @PatchMapping("/{id}/availability")
    public ModifierOptionResponse setAvailability(@PathVariable Long id,
            @Valid @RequestBody AvailabilityRequest request) {
        return optionService.setAvailability(id, request.available());
    }

    @Operation(operationId = "deleteModifierOption", summary = "Удалить вариант")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        optionService.delete(id);
    }
}
