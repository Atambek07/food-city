package kg.foodcity.order.notify;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderNumberService;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.OrderType;
import kg.foodcity.order.order.StatusChangedEvent;
import kg.foodcity.order.order.VenueOrder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Какие события уходят в Web Push (ТЗ §12: «готово, в пути, бронь»): подзаказ готов (кроме доставки), доставка в
 * пути, бронь подтверждена или скоро. Тексты — те же, что у Telegram, на языке заказа/брони. Payload для service
 * worker: {@code {title, body, url, tag}} — клик открывает страницу заказа или брони. Собирается перед коммитом,
 * уходит после ({@link PushSender}); ошибка сборки — только лог.
 */
@Component
public class PushNotifier {

    private static final Logger log = LoggerFactory.getLogger(PushNotifier.class);

    private final OrderRepository orders;
    private final OrderNumberService numbers;
    private final PushSubscriptions subscriptions;
    private final TelegramTexts texts;
    private final ApplicationEventPublisher events;
    private final ObjectMapper json;

    PushNotifier(OrderRepository orders, OrderNumberService numbers, PushSubscriptions subscriptions,
            TelegramTexts texts, ApplicationEventPublisher events, ObjectMapper json) {
        this.orders = orders;
        this.numbers = numbers;
        this.subscriptions = subscriptions;
        this.texts = texts;
        this.events = events;
        this.json = json;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void onStatusChanged(StatusChangedEvent event) {
        try {
            Order order = orders.findById(event.orderId()).orElseThrow();
            String body = body(order, event);
            if (body != null) {
                send(TgSubscription.SubjectType.ORDER, order.getPublicToken(), body, "/o/" + order.getPublicToken());
            }
        } catch (RuntimeException e) {
            log.error("Web Push: не удалось собрать уведомление заказа {}", event.orderId(), e);
        }
    }

    /** Бронь подтверждена или скоро (из {@code POST /internal/notify}). */
    void reservation(String token, String event, Lang lang) {
        send(TgSubscription.SubjectType.RESERVATION, token, texts.get(lang, "tg.reservation." + event), "/b/" + token);
    }

    private String body(Order order, StatusChangedEvent event) {
        Lang lang = order.getLang();
        String number = numbers.format(order.getNumber());
        if (event.venueOrderId() == null) {
            return "OUT_FOR_DELIVERY".equals(event.toStatus()) ? texts.get(lang, "tg.order.out", number) : null;
        }
        if (!"READY".equals(event.toStatus()) || order.getType() == OrderType.DELIVERY) {
            return null;
        }
        VenueOrder venueOrder = order.getVenueOrders().stream()
                .filter(v -> v.getId().equals(event.venueOrderId())).findFirst().orElseThrow();
        String venue = lang == Lang.kg ? venueOrder.getVenueNameKg() : venueOrder.getVenueNameRu();
        return texts.get(lang, order.isServeToTable() ? "tg.order.ready.table" : "tg.order.ready", number, venue);
    }

    private void send(TgSubscription.SubjectType type, String token, String body, String url) {
        var targets = subscriptions.find(type, token);
        if (targets.isEmpty()) {
            return;
        }
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("title", "Food City");
        payload.put("body", body);
        payload.put("url", url);
        payload.put("tag", token);
        String text;
        try {
            text = json.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        targets.forEach(target -> events.publishEvent(new PushMessage(target, text)));
    }
}
