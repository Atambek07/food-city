package kg.foodcity.order.setting;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Публичные флаги для фронта гостя (ТЗ v1.0 §3): что показывать, решает сервер, а не сборка фронта. */
@Tag(name = "config")
@RestController
public class PublicConfigController {

    private final SettingService settings;

    public PublicConfigController(SettingService settings) {
        this.settings = settings;
    }

    public record PublicConfig(boolean guestQrOrdering) {
    }

    @Operation(summary = "Публичные флаги: можно ли гостю самому заказать за столом по QR")
    @GetMapping("/api/config")
    public PublicConfig config() {
        return new PublicConfig(settings.getBoolean(SettingKey.GUEST_QR_ORDERING_ENABLED));
    }
}
