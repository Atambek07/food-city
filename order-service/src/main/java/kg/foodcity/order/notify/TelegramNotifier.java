package kg.foodcity.order.notify;

import java.util.List;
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
 * Смена статуса → сообщение подписчикам заказа в Telegram (ТЗ §12): подзаказ принят (с ETA), подзаказ готов
 * (кроме доставки — гостю он не нужен), доставка в пути. Текст собирается перед коммитом (ETA и все изменения уже
 * в памяти), а {@link TgMessage} уходит после коммита ({@link TelegramSender}); при откате — никуда. Ошибка сборки
 * только в лог: из-за уведомления смена статуса не откатывается.
 */
@Component
class TelegramNotifier {

    private static final Logger log = LoggerFactory.getLogger(TelegramNotifier.class);

    private final OrderRepository orders;
    private final OrderNumberService numbers;
    private final TgSubscriptionRepository subscriptions;
    private final TelegramTexts texts;
    private final ApplicationEventPublisher events;
    private final TgOrderButton orderButton;

    TelegramNotifier(OrderRepository orders, OrderNumberService numbers, TgSubscriptionRepository subscriptions,
            TelegramTexts texts, ApplicationEventPublisher events, TgOrderButton orderButton) {
        this.orders = orders;
        this.numbers = numbers;
        this.subscriptions = subscriptions;
        this.texts = texts;
        this.events = events;
        this.orderButton = orderButton;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void onStatusChanged(StatusChangedEvent event) {
        try {
            Order order = orders.findById(event.orderId()).orElseThrow();
            String text = text(order, event);
            if (text == null) {
                return;
            }
            List<Long> chats = subscriptions.findChatIds(TgSubscription.SubjectType.ORDER, order.getPublicToken());
            List<TgMessage.Button> buttons = orderButton.forOrder(order.getLang(), order.getPublicToken());
            chats.forEach(chatId -> events.publishEvent(new TgMessage(chatId, text, buttons)));
        } catch (RuntimeException e) {
            log.error("Telegram: не удалось собрать уведомление заказа {}", event.orderId(), e);
        }
    }

    private String text(Order order, StatusChangedEvent event) {
        Lang lang = order.getLang();
        String number = numbers.format(order.getNumber());
        if (event.venueOrderId() == null) {
            return switch (event.toStatus()) {
                case "OUT_FOR_DELIVERY" -> texts.get(lang, "tg.order.out", number);
                case "CANCELLED" -> texts.get(lang, "tg.order.cancelled", number);
                case "COMPLETED" -> texts.get(lang, "tg.order.completed", number);
                default -> null;
            };
        }
        VenueOrder venueOrder = order.getVenueOrders().stream()
                .filter(v -> v.getId().equals(event.venueOrderId())).findFirst().orElseThrow();
        String venue = lang == Lang.kg ? venueOrder.getVenueNameKg() : venueOrder.getVenueNameRu();
        return switch (event.toStatus()) {
            case "COOKING" -> texts.get(lang, "tg.order.accepted", number, venue, venueOrder.getEtaMinutes());
            case "READY" -> order.getType() == OrderType.DELIVERY ? null
                    : texts.get(lang, order.isServeToTable() ? "tg.order.ready.table" : "tg.order.ready", number, venue);
            default -> null;
        };
    }
}
