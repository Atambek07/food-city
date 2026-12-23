package kg.foodcity.order.order;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import kg.foodcity.order.common.ws.WsEvent;
import kg.foodcity.order.kitchen.dto.KitchenTicket;
import kg.foodcity.order.order.dto.OrderResponse;
import kg.foodcity.order.payment.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Изменения заказа → сообщения STOMP (ТЗ §11–12): гостю {@code /topic/orders/{token}} — тот же {@code PublicOrder},
 * что отдаёт {@code GET /api/orders/{token}}; точке {@code /topic/kitchen/{venueId}} — {@link KitchenTicket} только
 * изменившихся подзаказов.
 * <p>
 * События транзакции копятся и перед коммитом превращаются в сообщения один раз на заказ: заказ уже в памяти,
 * ленивые связи читаются, все изменения учтены. Уходят после коммита через
 * {@link kg.foodcity.order.common.ws.WsPublisher}; при откате — никуда. Ошибка сборки только в лог: из-за
 * уведомления смена статуса откатываться не должна (ТЗ §12).
 */
@Component
class OrderWsNotifier {

    private static final Logger log = LoggerFactory.getLogger(OrderWsNotifier.class);

    private final OrderRepository orderRepository;
    private final OrderNumberService numbers;
    private final ApplicationEventPublisher events;
    private final PaymentRepository paymentRepository;

    OrderWsNotifier(OrderRepository orderRepository, OrderNumberService numbers, ApplicationEventPublisher events,
            PaymentRepository paymentRepository) {
        this.orderRepository = orderRepository;
        this.numbers = numbers;
        this.events = events;
        this.paymentRepository = paymentRepository;
    }

    @EventListener
    void onOrderChanged(OrderChangedEvent event) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        @SuppressWarnings("unchecked")
        Map<Long, Set<Long>> changed = (Map<Long, Set<Long>>) TransactionSynchronizationManager.getResource(this);
        if (changed == null) {
            Map<Long, Set<Long>> collected = new LinkedHashMap<>();
            changed = collected;
            TransactionSynchronizationManager.bindResource(this, collected);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void beforeCommit(boolean readOnly) {
                    collected.forEach(OrderWsNotifier.this::publish);
                }

                @Override
                public void afterCompletion(int status) {
                    TransactionSynchronizationManager.unbindResourceIfPossible(OrderWsNotifier.this);
                }
            });
        }
        changed.computeIfAbsent(event.orderId(), id -> new LinkedHashSet<>()).addAll(event.venueOrderIds());
    }

    private void publish(Long orderId, Set<Long> venueOrderIds) {
        try {
            Order order = orderRepository.findById(orderId).orElseThrow();
            String number = numbers.format(order.getNumber());
            events.publishEvent(new WsEvent("/topic/orders/" + order.getPublicToken(), OrderResponse.from(order, number,
                    paymentRepository.findLastIdByOrderId(orderId))));
            for (VenueOrder venueOrder : order.getVenueOrders()) {
                // неоплаченный онлайн-заказ кухня не видит: он ещё может не состояться
                if (venueOrderIds.contains(venueOrder.getId())
                        && venueOrder.getStatus() != VenueOrderStatus.AWAITING_PAYMENT) {
                    events.publishEvent(new WsEvent("/topic/kitchen/" + venueOrder.getVenueId(),
                            KitchenTicket.from(venueOrder, number)));
                }
            }
        } catch (RuntimeException e) {
            log.error("WebSocket: не удалось собрать события заказа {}", orderId, e);
        }
    }
}
