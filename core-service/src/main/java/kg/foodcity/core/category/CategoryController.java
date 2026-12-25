package kg.foodcity.core.category;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.core.category.dto.CategoryRequest;
import kg.foodcity.core.category.dto.CategoryResponse;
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
 * HTTP-вход для категорий меню (контракт BK-04): CRUD {@code /api/manage/categories}.
 * Роль VENUE_MANAGER проверяет SecurityConfig по пути {@code /api/manage/**}, «своя точка» — сервис.
 */
@RestController
@RequestMapping("/api/manage/categories")
@Tag(name = "Категории меню", description = "Менеджер точки: разделы меню своей точки")
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @Operation(operationId = "listCategories", summary = "Категории своей точки (в порядке меню)")
    @GetMapping
    public List<CategoryResponse> list() {
        return categoryService.findAll();
    }

    @Operation(operationId = "getCategory", summary = "Категория по id (чужая точка → 403)")
    @GetMapping("/{id}")
    public CategoryResponse get(@PathVariable Long id) {
        return categoryService.findById(id);
    }

    @Operation(operationId = "createCategory", summary = "Создать категорию в своей точке (точка — из токена)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CategoryResponse create(@Valid @RequestBody CategoryRequest request) {
        return categoryService.create(request);
    }

    @Operation(operationId = "updateCategory", summary = "Изменить категорию")
    @PutMapping("/{id}")
    public CategoryResponse update(@PathVariable Long id, @Valid @RequestBody CategoryRequest request) {
        return categoryService.update(id, request);
    }

    @Operation(operationId = "deleteCategory", summary = "Удалить категорию (есть блюда → 409)")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        categoryService.delete(id);
    }
}
