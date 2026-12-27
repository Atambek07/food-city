package kg.foodcity.order.kitchen;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import kg.foodcity.order.kitchen.dto.AcceptRequest;
import kg.foodcity.order.kitchen.dto.CancelRequest;
import kg.foodcity.order.kitchen.dto.KitchenTicket;
import kg.foodcity.order.order.Station;
import kg.foodcity.order.order.VenueOrderStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * API кухни (ТЗ §11, order.yaml тег kitchen). Роли COOK и VENUE_MANAGER — в SecurityConfig, своя точка — в
 * {@link KitchenService}. Контроллер подзаказ не загружает: это делает сервис под блокировкой заказа.
 * Отдельного {@code cooking} нет: в {@code COOKING} переводит {@code accept} (решение AT-03 №11).
 */
@RestController
@RequestMapping("/api/kitchen/orders")
@Tag(name = "kitchen", description = "Экран кухни")
public class KitchenController {

    private final KitchenService kitchenService;

    public KitchenController(KitchenService kitchenService) {
        this.kitchenService = kitchenService;
    }

    @Operation(summary = "Подзаказы своей точки (фильтр по статусу и цеху)")
    @GetMapping
    public List<KitchenTicket> list(@RequestParam(required = false) VenueOrderStatus status,
            @RequestParam(required = false) Station station) {
        return kitchenService.list(status, station);
    }

    /** Задержка: сколько минут добавить и почему (причину видит персонал, гость — только новое время). */
    public record DelayRequest(
            @jakarta.validation.constraints.NotNull(message = "Укажите, на сколько минут продлить")
            @jakarta.validation.constraints.Min(value = 1, message = "Продлить — от 1 до 120 минут")
            @jakarta.validation.constraints.Max(value = 120, message = "Продлить — от 1 до 120 минут")
            Integer addMinutes,
            @jakarta.validation.constraints.NotBlank(message = "Укажите причину задержки")
            @jakarta.validation.constraints.Size(max = 200, message = "Причина — до 200 символов")
            String reason) {
    }

    @Operation(summary = "Задержка готовящегося подзаказа: +минуты и причина (R3)")
    @PostMapping("/{id}/delay")
    public KitchenTicket delay(@PathVariable Long id, @Valid @RequestBody DelayRequest request,
            @AuthenticationPrincipal Jwt cook) {
        return kitchenService.delay(id, request.addMinutes(), request.reason(), cook.getSubject());
    }

    @Operation(summary = "Принять подзаказ с ETA: NEW → COOKING")
    @PostMapping("/{id}/accept")
    public KitchenTicket accept(@PathVariable Long id, @Valid @RequestBody AcceptRequest request,
            @AuthenticationPrincipal Jwt cook) {
        return kitchenService.accept(id, request.etaMinutes(), cook.getSubject());
    }

    @Operation(summary = "«Готово»: весь подзаказ, позиции одного цеха (station) или одна позиция (item, R3b)")
    @PostMapping("/{id}/ready")
    public KitchenTicket ready(@PathVariable Long id, @RequestParam(required = false) Station station,
            @RequestParam(required = false) Long item, @AuthenticationPrincipal Jwt cook) {
        return kitchenService.ready(id, station, item, cook.getSubject());
    }

    @Operation(summary = "«Выдано»: READY → HANDED_OVER")
    @PostMapping("/{id}/handed")
    public KitchenTicket handed(@PathVariable Long id, @AuthenticationPrincipal Jwt cook) {
        return kitchenService.handOver(id, cook.getSubject());
    }

    public record RollbackRequest(
            @NotBlank(message = "Укажите причину отката")
            @Size(max = 200, message = "Причина длиннее 200 символов")
            String reason) {
    }

    @Operation(summary = "Откатить ошибочный статус на шаг: READY → COOKING, HANDED_OVER → READY (R3c)")
    @PostMapping("/{id}/rollback")
    public KitchenTicket rollback(@PathVariable Long id, @Valid @RequestBody RollbackRequest request,
            @AuthenticationPrincipal Jwt cook) {
        return kitchenService.rollback(id, request.reason(), cook.getSubject());
    }

    @Operation(summary = "Отменить подзаказ с причиной")
    @PostMapping("/{id}/cancel")
    public KitchenTicket cancel(@PathVariable Long id, @Valid @RequestBody CancelRequest request,
            @AuthenticationPrincipal Jwt cook) {
        return kitchenService.cancel(id, request.reason(), cook.getSubject());
    }
}
