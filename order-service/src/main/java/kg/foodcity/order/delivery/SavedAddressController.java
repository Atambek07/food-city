package kg.foodcity.order.delivery;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** {@code /api/me/addresses} — сохранённые адреса клиента (роль CUSTOMER — SecurityConfig, {@code /api/me/**}). */
@RestController
@Tag(name = "customer")
public class SavedAddressController {

    private final SavedAddressService addresses;

    public SavedAddressController(SavedAddressService addresses) {
        this.addresses = addresses;
    }

    @Operation(operationId = "listMyAddresses", summary = "Сохранённые адреса доставки (последние 5, новые сверху)")
    @GetMapping("/api/me/addresses")
    public List<SavedAddressService.SavedAddress> list(@AuthenticationPrincipal Jwt caller) {
        return addresses.list(Long.valueOf(caller.getSubject()));
    }

    @Operation(operationId = "deleteMyAddress", summary = "Удалить свой сохранённый адрес (чужой или несуществующий — 404)")
    @DeleteMapping("/api/me/addresses/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt caller, @PathVariable Long id) {
        addresses.delete(Long.valueOf(caller.getSubject()), id);
    }
}
