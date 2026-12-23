package kg.foodcity.order.order;

import kg.foodcity.order.common.ws.WsEvent;
import kg.foodcity.order.kitchen.dto.KitchenTicket;
import kg.foodcity.order.order.dto.OrderResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Изменение заказа → сообщения STOMP (ТЗ §11–12): гостю {@code /topic/orders/{token}} — тот же {@code PublicOrder},
 * что отдаёт {@code GET /api/orders/{token}}; каждой точке {@code /topic/kitchen/{venueId}} — её {@link KitchenTicket}.
 * <p>
 * Собирается перед коммитом, в той же транзакции: заказ уже в памяти, ленивые связи читаются, а все изменения
 * транзакции учтены. Уходит после коммита через {@link kg.foodcity.order.common.ws.WsPublisher}; при откате — никуда.
 * Ошибка сборки только в лог: из-за уведомления смена статуса откатываться не должна (ТЗ §12).
 */
@Component
class OrderWsNotifier {

    private static final Logger log = LoggerFactory.getLogger(OrderWsNotifier.class);

    private final OrderRepository orderRepository;
    private final OrderNumberService numbers;
    private final ApplicationEventPublisher events;

    OrderWsNotifier(OrderRepository orderRepository, OrderNumberService numbers, ApplicationEventPublisher events) {
        this.orderRepository = orderRepository;
        this.numbers = numbers;
        this.events = events;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void onOrderChanged(OrderChangedEvent event) {
        try {
            Order order = orderRepository.findById(event.orderId()).orElseThrow();
            String number = numbers.format(order.getNumber());
            events.publishEvent(new WsEvent("/topic/orders/" + order.getPublicToken(), OrderResponse.from(order, number)));
            for (VenueOrder venueOrder : order.getVenueOrders()) {
                // неоплаченный онлайн-заказ кухня не видит: он ещё может не состояться
                if (venueOrder.getStatus() != VenueOrderStatus.AWAITING_PAYMENT) {
                    events.publishEvent(new WsEvent("/topic/kitchen/" + venueOrder.getVenueId(),
                            KitchenTicket.from(venueOrder, number)));
                }
            }
        } catch (RuntimeException e) {
            log.error("WebSocket: не удалось собрать события заказа {}", event.orderId(), e);
        }
    }
}
