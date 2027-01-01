package kg.foodcity.core.dish;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.core.dish.dto.AvailabilityRequest;
import kg.foodcity.core.dish.dto.DishRequest;
import kg.foodcity.core.dish.dto.DishResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
import org.springframework.web.multipart.MultipartFile;

/**
 * HTTP-вход для блюд (контракт BK-04): CRUD {@code /api/manage/dishes} и загрузка фото блюда; стоп-лист блюда (BK-07).
 * Роль VENUE_MANAGER проверяет SecurityConfig по пути {@code /api/manage/**} (стоп-лист — ещё и COOK),
 * «своя точка» — сервис.
 */
@RestController
@RequestMapping("/api/manage/dishes")
@Tag(name = "Блюда", description = "Менеджер точки: блюда меню своей точки")
public class DishController {

    private final DishService dishService;

    public DishController(DishService dishService) {
        this.dishService = dishService;
    }

    @Operation(operationId = "listDishes", summary = "Блюда своей точки, все (и в стоп-листе, и скрытые по расписанию); фильтр по категории")
    @GetMapping
    public List<DishResponse> list(@RequestParam(required = false) Long categoryId) {
        return dishService.findAll(categoryId);
    }

    @Operation(operationId = "getDish", summary = "Блюдо по id (чужая точка → 403)")
    @GetMapping("/{id}")
    public DishResponse get(@PathVariable Long id) {
        return dishService.findById(id);
    }

    @Operation(operationId = "createDish", summary = "Создать блюдо в своей точке (категория — той же точки)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DishResponse create(@Valid @RequestBody DishRequest request) {
        return dishService.create(request);
    }

    @Operation(operationId = "updateDish", summary = "Изменить блюдо (нужна текущая version; устарела → 409)")
    @PutMapping("/{id}")
    public DishResponse update(@PathVariable Long id, @Valid @RequestBody DishRequest request) {
        return dishService.update(id, request);
    }

    @Operation(operationId = "uploadDishImage", summary = "Загрузить фото блюда (поле file: JPEG, PNG или WebP до 5 МБ)",
            responses = {
                @ApiResponse(responseCode = "200", description = "Блюдо с новым imageUrl"),
                @ApiResponse(responseCode = "400", description = "Нет поля file, не JPEG/PNG/WebP или больше 5 МБ"),
                @ApiResponse(responseCode = "403", description = "Блюдо другой точки"),
                @ApiResponse(responseCode = "404", description = "Блюда нет"),
                @ApiResponse(responseCode = "413", description = "Файл больше 10 МБ — лимит Spring, до сервиса не доходит")
            })
    @PostMapping(value = "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DishResponse uploadImage(@PathVariable Long id, @RequestParam("file") MultipartFile file) {
        return dishService.uploadImage(id, file);
    }

    @Operation(operationId = "setDishAvailability",
            summary = "Стоп-лист блюда: повар или менеджер своей точки (available=false — на стоп)",
            responses = {
                @ApiResponse(responseCode = "200", description = "Новое состояние"),
                @ApiResponse(responseCode = "400", description = "Нет поля available"),
                @ApiResponse(responseCode = "403", description = "Другая роль или блюдо другой точки"),
                @ApiResponse(responseCode = "404", description = "Блюда нет")
            })
    @PatchMapping("/{id}/availability")
    public DishResponse setAvailability(@PathVariable Long id, @Valid @RequestBody AvailabilityRequest request) {
        return dishService.setAvailability(id, request.available());
    }

    @Operation(operationId = "deleteDish", summary = "Удалить блюдо (входит в комбо → 409)")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        dishService.delete(id);
    }
}
