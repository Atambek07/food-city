package kg.foodcity.core.auth;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.core.auth.dto.CookRequest;
import kg.foodcity.core.auth.dto.UserResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Повара своей точки (ТЗ §4). Доступ только VENUE_MANAGER — правило /api/manage/** в SecurityConfig. */
@RestController
@RequestMapping("/api/manage/cooks")
@Tag(name = "Повара точки", description = "Менеджер: повара своей точки")
public class ManagerCookController {

    private final ManagerCookService service;

    public ManagerCookController(ManagerCookService service) {
        this.service = service;
    }

    @Operation(operationId = "manageListCooks", summary = "Повара своей точки")
    @GetMapping
    public List<UserResponse> list() {
        return service.list();
    }

    @Operation(operationId = "manageCreateCook", summary = "Добавить повара своей точки")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse create(@Valid @RequestBody CookRequest request) {
        return service.create(request);
    }

    @Operation(operationId = "manageUpdateCook", summary = "Изменить или отключить повара своей точки")
    @PutMapping("/{id}")
    public UserResponse update(@PathVariable Long id, @Valid @RequestBody CookRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return service.update(id, request, Long.valueOf(jwt.getSubject()));
    }
}
