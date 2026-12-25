package kg.foodcity.core.menu;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import kg.foodcity.core.menu.dto.MenuResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP-вход для гостя: меню точки (BK-06). Без токена — путь открыт в SecurityConfig.
 * Контроллер тонкий: принял параметры → один вызов сервиса → вернул DTO. Ошибки ловит GlobalExceptionHandler.
 */
@RestController
@Tag(name = "Меню", description = "Гость: меню точки, без входа")
public class MenuController {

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
}
