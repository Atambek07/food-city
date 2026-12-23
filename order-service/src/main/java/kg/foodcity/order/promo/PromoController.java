package kg.foodcity.order.promo;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.order.promo.dto.PromoRequest;
import kg.foodcity.order.promo.dto.PromoResponse;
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

/** Промокоды админа (order.yaml {@code /api/admin/promos}); роль ADMIN — в SecurityConfig. */
@RestController
@RequestMapping("/api/admin/promos")
@Tag(name = "admin", description = "Администратор")
public class PromoController {

    private final PromoService promoService;

    public PromoController(PromoService promoService) {
        this.promoService = promoService;
    }

    @Operation(summary = "Промокоды")
    @GetMapping
    public List<PromoResponse> list() {
        return promoService.list();
    }

    @Operation(summary = "Создать промокод")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PromoResponse create(@Valid @RequestBody PromoRequest request) {
        return promoService.create(request);
    }

    @Operation(summary = "Промокод")
    @GetMapping("/{id}")
    public PromoResponse get(@PathVariable Long id) {
        return promoService.get(id);
    }

    @Operation(summary = "Изменить промокод")
    @PutMapping("/{id}")
    public PromoResponse update(@PathVariable Long id, @Valid @RequestBody PromoRequest request) {
        return promoService.update(id, request);
    }

    @Operation(summary = "Удалить промокод (применявшийся — 409)")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        promoService.delete(id);
    }
}
