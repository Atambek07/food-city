package kg.foodcity.order.notify;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Clock;
import java.time.LocalDate;
import kg.foodcity.order.common.config.AppProperties;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.error.ServiceUnavailableException;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.OrderRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Уведомления гостю (ТЗ §12, order.yaml): ссылка на бота для страницы заказа и {@code POST /internal/notify} —
 * уведомление о брони от core (каналы держит order). {@code /internal/**} защищает {@code X-Internal-Key}
 * (InternalKeyFilter), как остальные межсервисные вызовы.
 */
@RestController
@Tag(name = "notify", description = "Telegram и Web Push: ссылка на бота, подписка браузера, уведомления о брони от core")
public class NotifyController {

    /**
     * Тело {@code POST /internal/notify} (схема {@code NotifyRequest}). {@code customerId} (Web Push клиента [Э2]) и
     * {@code reservationStatus} (страница брони) пока не используются — на будущее, они в контракте order.yaml.
     */
    public record NotifyRequest(@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{32}") String reservationToken,
            Long customerId, @NotNull Event event, String reservationStatus, @NotNull Lang lang) {
    }

    public enum Event { CONFIRMED, REMINDER, STATUS_CHANGED }

    public record TelegramLink(String url) {
    }

    private final OrderRepository orders;
    private final TgSubscriptionRepository subscriptions;
    private final TelegramTexts texts;
    private final ApplicationEventPublisher events;
    private final PushNotifier push;
    private final String botUsername;
    private final Clock clock;

    NotifyController(OrderRepository orders, TgSubscriptionRepository subscriptions, TelegramTexts texts,
            ApplicationEventPublisher events, PushNotifier push, AppProperties app, Clock clock) {
        String botUsername = app.telegram().username() != null ? app.telegram().username() : "";
        this.clock = clock;
        this.push = push;
        this.orders = orders;
        this.subscriptions = subscriptions;
        this.texts = texts;
        this.events = events;
        this.botUsername = botUsername.startsWith("@") ? botUsername.substring(1) : botUsername;
    }

    @Operation(summary = "Ссылка на Telegram-бота для заказа (503 — бот не настроен)")
    @GetMapping("/api/orders/{token}/telegram-link")
    public TelegramLink telegramLink(@PathVariable String token) {
        if (orders.findIdByPublicToken(token).isEmpty()) {
            throw new NotFoundException("Заказ не найден");
        }
        if (botUsername.isBlank()) {
            throw new ServiceUnavailableException("Telegram-бот не настроен");
        }
        return new TelegramLink("https://t.me/" + botUsername + "?start=" + token);
    }

    /**
     * Бронь подтверждена или скоро (ТЗ §12) → сообщение подписчикам брони; {@code STATUS_CHANGED} в Telegram не
     * уходит (в ТЗ его нет, это событие для страницы брони). Отправка асинхронная — ответ 202 сразу. Повтор того же
     * события той же брони в тот же день (ретрай core) — 202 без дубля (таблица {@code notify_dedup}).
     */
    @Operation(summary = "Уведомить гостя о брони (core → order)")
    @PostMapping("/internal/notify")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void notifyReservation(@Valid @RequestBody NotifyRequest request) {
        if (request.event() == Event.STATUS_CHANGED) {
            return;
        }
        String key = request.reservationToken() + ":" + request.event() + ":" + LocalDate.now(clock);
        if (subscriptions.rememberNotify(key) == 0) {
            return;
        }
        String text = texts.get(request.lang(), "tg.reservation." + request.event().name());
        subscriptions.findChatIds(TgSubscription.SubjectType.RESERVATION, request.reservationToken())
                .forEach(chatId -> events.publishEvent(new TgMessage(chatId, text)));
        push.reservation(request.reservationToken(), request.event().name(), request.lang());
    }
}
