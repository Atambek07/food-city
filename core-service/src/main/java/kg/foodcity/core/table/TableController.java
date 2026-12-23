package kg.foodcity.core.table;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import kg.foodcity.core.common.error.ForbiddenException;
import kg.foodcity.core.table.dto.TablePublicResponse;
import kg.foodcity.core.table.dto.TableRequest;
import kg.foodcity.core.table.dto.TableResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP-вход для столов (контракт BK-03): CRUD {@code /api/admin/tables} для админа и
 * {@code GET /api/tables/{qrToken}} для гостя без входа (оба правила уже есть в SecurityConfig).
 * Контроллер тонкий: принял DTO → один вызов сервиса → вернул DTO. Ошибки ловит GlobalExceptionHandler.
 */
@RestController
@Tag(name = "Столы", description = "Столы в залах и вход по QR")
public class TableController {

    private final TableService tableService;

    public TableController(TableService tableService) {
        this.tableService = tableService;
    }

    /** Гость отсканировал QR на столе: фронт открывает /t/{token} и спрашивает, что это за стол. */
    @Operation(summary = "Стол по QR-токену (гость, без входа)")
    @GetMapping("/api/tables/{qrToken}")
    public TablePublicResponse byQrToken(@PathVariable String qrToken) {
        return tableService.findByQrToken(qrToken);
    }

    /** Официант принимает заказ у стола без QR: вводит номер, получает стол (с qrToken для заказа). */
    @Operation(summary = "Официант: стол своего зала по номеру")
    @GetMapping("/api/waiter/tables")
    public TableResponse waiterTable(@RequestParam String number, @AuthenticationPrincipal Jwt jwt) {
        Number hallId = jwt.getClaim("hallId");
        if (hallId == null) {
            throw new ForbiddenException("Официант не привязан к залу");
        }
        return tableService.findForWaiter(hallId.longValue(), number);
    }

    @Operation(summary = "Админка: столы, можно одного зала (?hallId=)")
    @GetMapping("/api/admin/tables")
    public List<TableResponse> list(@RequestParam(required = false) Long hallId) {
        return tableService.findAll(hallId);
    }

    @Operation(summary = "Админка: стол по id")
    @GetMapping("/api/admin/tables/{id}")
    public TableResponse get(@PathVariable Long id) {
        return tableService.findById(id);
    }

    @Operation(summary = "Админка: создать стол (qrToken выдаёт сервер)")
    @PostMapping("/api/admin/tables")
    @ResponseStatus(HttpStatus.CREATED)
    public TableResponse create(@Valid @RequestBody TableRequest request) {
        return tableService.create(request);
    }

    @Operation(summary = "Админка: изменить стол (qrToken не меняется)")
    @PutMapping("/api/admin/tables/{id}")
    public TableResponse update(@PathVariable Long id, @Valid @RequestBody TableRequest request) {
        return tableService.update(id, request);
    }

    @Operation(summary = "Админка: удалить стол")
    @DeleteMapping("/api/admin/tables/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        tableService.delete(id);
    }
}
