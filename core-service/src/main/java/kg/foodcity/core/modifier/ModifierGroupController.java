package kg.foodcity.core.modifier;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.core.modifier.dto.ModifierGroupRequest;
import kg.foodcity.core.modifier.dto.ModifierGroupResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP-вход для групп модификаторов (контракт BK-05): CRUD {@code /api/manage/modifier-groups}.
 * Роль VENUE_MANAGER проверяет SecurityConfig по пути {@code /api/manage/**}, «своя точка» — сервис.
 */
@RestController
@RequestMapping("/api/manage/modifier-groups")
@Tag(name = "Модификаторы: группы", description = "Менеджер точки: группы выбора у блюд своей точки (SINGLE/MULTI)")
public class ModifierGroupController {

    private final ModifierGroupService groupService;

    public ModifierGroupController(ModifierGroupService groupService) {
        this.groupService = groupService;
    }

    @Operation(operationId = "listModifierGroups",
            summary = "Группы блюда с вариантами (чужое блюдо → 403, нет такого блюда → пустой список)")
    @GetMapping
    public List<ModifierGroupResponse> list(@RequestParam Long dishId) {
        return groupService.findAllByDish(dishId);
    }

    @Operation(operationId = "getModifierGroup", summary = "Группа по id с вариантами (чужая точка → 403)")
    @GetMapping("/{id}")
    public ModifierGroupResponse get(@PathVariable Long id) {
        return groupService.findById(id);
    }

    @Operation(operationId = "createModifierGroup",
            summary = "Создать группу у блюда своей точки (SINGLE → maxSelect 1; minSelect ≤ maxSelect; "
                    + "required → minSelect ≥ 1, иначе 400)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ModifierGroupResponse create(@Valid @RequestBody ModifierGroupRequest request) {
        return groupService.create(request);
    }

    @Operation(operationId = "updateModifierGroup",
            summary = "Изменить группу (те же правила; можно перенести на другое блюдо своей точки)")
    @PutMapping("/{id}")
    public ModifierGroupResponse update(@PathVariable Long id, @Valid @RequestBody ModifierGroupRequest request) {
        return groupService.update(id, request);
    }

    @Operation(operationId = "deleteModifierGroup", summary = "Удалить группу вместе с её вариантами")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        groupService.delete(id);
    }
}
