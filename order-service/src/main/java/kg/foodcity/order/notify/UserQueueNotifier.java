package kg.foodcity.order.notify;

import kg.foodcity.order.common.ws.UserWsEvent;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderNumberService;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.StatusChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Личное уведомление вошедшему клиенту (ЛР 8, {@code convertAndSendToUser}): о любой смене статуса его заказа — в
 * {@code /user/queue/notifications}, рядом с Telegram и Web Push. Заказ гостя без входа ({@code customerId = null})
 * сюда не идёт: у него есть {@code /topic/orders/{token}}. Тело {@link OrderStatusNotification}, текст строит клиент
 * на своём языке. Собирается перед коммитом, уходит после; ошибка сборки — только лог.
 */
@Component
class UserQueueNotifier {

    private static final Logger log = LoggerFactory.getLogger(UserQueueNotifier.class);

    private final OrderRepository orders;
    private final OrderNumberService numbers;
    private final ApplicationEventPublisher events;

    UserQueueNotifier(OrderRepository orders, OrderNumberService numbers, ApplicationEventPublisher events) {
        this.orders = orders;
        this.numbers = numbers;
        this.events = events;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void onStatusChanged(StatusChangedEvent event) {
        try {
            Order order = orders.findById(event.orderId()).orElseThrow();
            if (order.getCustomerId() == null) {
                return;
            }
            events.publishEvent(new UserWsEvent(String.valueOf(order.getCustomerId()), new OrderStatusNotification(
                    order.getPublicToken(), numbers.format(order.getNumber()), event.toStatus())));
        } catch (RuntimeException e) {
            log.error("WebSocket: не удалось собрать личное уведомление заказа {}", event.orderId(), e);
        }
    }

    /** Тело сообщения личной очереди: ссылка {@code /o/{token}}, номер заказа и новый статус (подзаказа или заказа). */
    public record OrderStatusNotification(String token, String number, String status) {
    }
}
