package kg.foodcity.core.dish;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.core.dish.dto.DishRequest;
import kg.foodcity.core.dish.dto.DishResponse;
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
 * HTTP-вход для блюд (контракт BK-04): CRUD {@code /api/manage/dishes}.
 * Роль VENUE_MANAGER проверяет SecurityConfig по пути {@code /api/manage/**}, «своя точка» — сервис.
 */
@RestController
@RequestMapping("/api/manage/dishes")
@Tag(name = "Блюда", description = "Менеджер точки: блюда меню своей точки")
public class DishController {

    private final DishService dishService;

    public DishController(DishService dishService) {
        this.dishService = dishService;
    }

    @Operation(summary = "Блюда своей точки, все (и в стоп-листе, и скрытые по расписанию); фильтр по категории")
    @GetMapping
    public List<DishResponse> list(@RequestParam(required = false) Long categoryId) {
        return dishService.findAll(categoryId);
    }

    @Operation(summary = "Блюдо по id (чужая точка → 403)")
    @GetMapping("/{id}")
    public DishResponse get(@PathVariable Long id) {
        return dishService.findById(id);
    }

    @Operation(summary = "Создать блюдо в своей точке (категория — той же точки)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DishResponse create(@Valid @RequestBody DishRequest request) {
        return dishService.create(request);
    }

    @Operation(summary = "Изменить блюдо (нужна текущая version; устарела → 409)")
    @PutMapping("/{id}")
    public DishResponse update(@PathVariable Long id, @Valid @RequestBody DishRequest request) {
        return dishService.update(id, request);
    }

    @Operation(summary = "Удалить блюдо")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        dishService.delete(id);
    }
}
