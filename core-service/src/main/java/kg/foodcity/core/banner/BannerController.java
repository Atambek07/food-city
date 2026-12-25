package kg.foodcity.core.banner;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.core.banner.dto.BannerRequest;
import kg.foodcity.core.banner.dto.BannerResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP-вход для баннеров акций (контракт BK-11): {@code GET /api/banners} для гостя (путь открыт в SecurityConfig)
 * и CRUD {@code /api/admin/banners} для админа (роль ADMIN проверяет SecurityConfig по пути {@code /api/admin/**}).
 * Контроллер тонкий: принял DTO → один вызов сервиса → вернул DTO. Ошибки ловит GlobalExceptionHandler.
 */
@RestController
@Tag(name = "Баннеры", description = "Баннеры акций на главной")
public class BannerController {

    private final BannerService bannerService;

    public BannerController(BannerService bannerService) {
        this.bannerService = bannerService;
    }

    /** Гость: баннеры на главной — только активные сейчас (время Бишкека), по sortOrder. */
    @Operation(operationId = "listBanners", summary = "Баннеры на главной: только активные сейчас, по sortOrder")
    @GetMapping("/api/banners")
    public List<BannerResponse> list() {
        return bannerService.findActive();
    }

    @Operation(operationId = "adminListBanners", summary = "Админка: все баннеры, включая неактивные")
    @GetMapping("/api/admin/banners")
    public List<BannerResponse> adminList() {
        return bannerService.findAll();
    }

    @Operation(operationId = "adminGetBanner", summary = "Админка: баннер по id")
    @GetMapping("/api/admin/banners/{id}")
    public BannerResponse get(@PathVariable Long id) {
        return bannerService.findById(id);
    }

    @Operation(operationId = "adminCreateBanner", summary = "Админка: создать баннер (endsAt раньше startsAt → 400)")
    @PostMapping("/api/admin/banners")
    @ResponseStatus(HttpStatus.CREATED)
    public BannerResponse create(@Valid @RequestBody BannerRequest request) {
        return bannerService.create(request);
    }

    @Operation(operationId = "adminUpdateBanner", summary = "Админка: изменить баннер")
    @PutMapping("/api/admin/banners/{id}")
    public BannerResponse update(@PathVariable Long id, @Valid @RequestBody BannerRequest request) {
        return bannerService.update(id, request);
    }

    @Operation(operationId = "adminDeleteBanner", summary = "Админка: удалить баннер")
    @DeleteMapping("/api/admin/banners/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        bannerService.delete(id);
    }
}
