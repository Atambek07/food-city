package kg.foodcity.order.notify;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import kg.foodcity.order.common.config.AppProperties;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.error.ServiceUnavailableException;
import kg.foodcity.order.order.OrderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Подписка браузера на Web Push (ТЗ §12 [Э2], AT-14b-webpush) со страницы заказа или брони, без входа — по
 * секретному токену. Не больше {@value #MAX_PER_SUBJECT} браузеров на заказ/бронь (защита от мусора). Токен брони
 * не проверяется: брони живут в core, как и у Telegram ({@code /start r_<token>}).
 */
@RestController
@Tag(name = "notify")
public class PushController {

    static final int MAX_PER_SUBJECT = 5;

    public record Keys(@NotBlank @Size(max = 200) String p256dh, @NotBlank @Size(max = 100) String auth) {
    }

    /** Схема {@code PushSubscription} (PushSubscription.toJSON()); адрес только https. */
    public record Subscription(@NotBlank @Size(max = 1000) @Pattern(regexp = "https://\\S+") String endpoint,
            @NotNull @Valid Keys keys) {
    }

    public record PublicKey(String publicKey) {
    }

    private final OrderRepository orders;
    private final PushSubscriptions subscriptions;
    private final String publicKey;

    PushController(OrderRepository orders, PushSubscriptions subscriptions,
            AppProperties app) {
        String publicKey = app.push().publicKey();
        this.orders = orders;
        this.subscriptions = subscriptions;
        this.publicKey = publicKey;
    }

    @Operation(operationId = "getPushPublicKey", summary = "VAPID-ключ для подписки браузера (503 — Web Push выключен)")
    @GetMapping("/api/push/public-key")
    public PublicKey publicKey() {
        if (!PushEnabled.isSet(publicKey)) {
            throw new ServiceUnavailableException("Web Push не настроен");
        }
        return new PublicKey(publicKey);
    }

    @Operation(operationId = "subscribeOrderPush", summary = "Подписка на Web Push по заказу")
    @PostMapping("/api/orders/{token}/push-subscribe")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void subscribeOrder(@PathVariable String token, @Valid @RequestBody Subscription body) {
        if (orders.findIdByPublicToken(token).isEmpty()) {
            throw new NotFoundException("Заказ не найден");
        }
        save(TgSubscription.SubjectType.ORDER, token, body);
    }

    @Operation(operationId = "subscribeReservationPush", summary = "Подписка на Web Push по брони")
    @PostMapping("/api/reservations/{token}/push-subscribe")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void subscribeReservation(@PathVariable String token, @Valid @RequestBody Subscription body) {
        if (!token.matches("[A-Za-z0-9_-]{32}")) {
            throw new BadRequestException("Неверная ссылка на бронь");
        }
        save(TgSubscription.SubjectType.RESERVATION, token, body);
    }

    /**
     * Push-сервисы браузеров: Chrome/Edge (FCM), Firefox (Mozilla), Safari (Apple), старый Edge (WNS). Другой хост —
     * 400: сервер сам шлёт POST на этот адрес, без списка это был бы запрос во внутреннюю сеть по воле гостя (SSRF).
     */
    static boolean knownPushService(String endpoint) {
        try {
            java.net.URI uri = java.net.URI.create(endpoint);
            String host = uri.getHost();
            if (!"https".equals(uri.getScheme()) || host == null || uri.getUserInfo() != null) {
                return false;
            }
            host = host.toLowerCase(java.util.Locale.ROOT);
            return java.util.Set.of("fcm.googleapis.com", "android.googleapis.com",
                    "updates.push.services.mozilla.com", "web.push.apple.com").contains(host)
                    || host.endsWith(".push.apple.com") || host.endsWith(".notify.windows.com");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private void save(TgSubscription.SubjectType type, String token, Subscription body) {
        if (!knownPushService(body.endpoint())) {
            throw new BadRequestException("Адрес подписки не от сервиса уведомлений браузера");
        }
        // повтор того же браузера в лимит не упирается
        if (!subscriptions.exists(type, token, body.endpoint()) && subscriptions.count(type, token) >= MAX_PER_SUBJECT) {
            throw new ConflictException("Слишком много подписок на уведомления");
        }
        subscriptions.save(type, token, body.endpoint(), body.keys().p256dh(), body.keys().auth());
    }
}
