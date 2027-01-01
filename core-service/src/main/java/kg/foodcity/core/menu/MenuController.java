package kg.foodcity.core.menu;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import kg.foodcity.core.common.PageResponse;
import kg.foodcity.core.dish.dto.DishResponse;
import kg.foodcity.core.menu.dto.MenuResponse;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP-вход для гостя: меню точки и поиск блюд (BK-06). Без токена — оба пути открыты в SecurityConfig.
 * Контроллер тонкий: принял параметры → один вызов сервиса → вернул DTO. Ошибки ловит GlobalExceptionHandler.
 * <p>
 * {@code @Validated} включает проверку параметров запроса ({@code @Size}, {@code @Min}) — как в BookingController:
 * неверный параметр → 400 ProblemDetail {@code /problems/validation}.
 */
@RestController
@Validated
@Tag(name = "Меню", description = "Гость: меню точки и поиск блюд, без входа")
public class MenuController {

    /** Больше — сдвиг (page × 20) не влезет в int, и вместо 400 был бы 500. */
    static final int MAX_PAGE = Integer.MAX_VALUE / MenuService.PAGE_SIZE;

    private final MenuService menuService;

    public MenuController(MenuService menuService) {
        this.menuService = menuService;
    }

    @Operation(operationId = "getVenueMenu",
            summary = "Меню точки одним запросом: категории → блюда → модификаторы (нет точки → 404)")
    @GetMapping("/api/venues/{slug}/menu")
    public MenuResponse menu(@PathVariable String slug) {
        return menuService.findBySlug(slug);
    }

    @Operation(operationId = "searchDishes",
            summary = "Поиск блюд во всех точках: по названию KG/RU и тегам (все теги сразу), 20 на страницу")
    @GetMapping("/api/search")
    public PageResponse<DishResponse> search(
            @Parameter(description = "Текст в названии блюда, без учёта регистра")
            @RequestParam(required = false) @Size(max = 100, message = "Текст поиска — не длиннее 100 символов")
            String q,
            @Parameter(description = "Коды тегов через запятую: tags=spicy,vegetarian — у блюда должны быть все")
            @RequestParam(required = false) List<String> tags,
            @Parameter(description = "Номер страницы с 0")
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "Номер страницы — с 0")
            @Max(value = MAX_PAGE, message = "Слишком большой номер страницы") int page) {
        return menuService.search(q, tags, page);
    }
}
