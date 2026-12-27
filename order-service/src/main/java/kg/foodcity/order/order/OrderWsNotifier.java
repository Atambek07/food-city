package kg.foodcity.order.order;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import kg.foodcity.order.board.BoardPublisher;
import kg.foodcity.order.common.ws.WsEvent;
import kg.foodcity.order.kitchen.dto.KitchenTicket;
import kg.foodcity.order.order.dto.OrderResponse;
import kg.foodcity.order.order.dto.StaffOrderResponse;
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
 * изменившихся подзаказов; официанту зала {@code /topic/waiter/{hallId}} — те же {@link KitchenTicket} заказов за
 * столом с подачей (клиент показывает {@code READY}, по {@code paymentStatus} видит «оплачено»); кассе
 * {@code /topic/cashier} — полный заказ ({@code Order}) при любом изменении (AT-07); табло {@code /topic/board} —
 * всё табло ({@link kg.foodcity.order.board.Board}), если изменился хоть один подзаказ; читается после коммита
 * ({@link BoardPublisher}, AT-11).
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
    private final BoardPublisher boardPublisher;

    OrderWsNotifier(OrderRepository orderRepository, OrderNumberService numbers, ApplicationEventPublisher events,
            PaymentRepository paymentRepository, BoardPublisher boardPublisher) {
        this.orderRepository = orderRepository;
        this.numbers = numbers;
        this.events = events;
        this.paymentRepository = paymentRepository;
        this.boardPublisher = boardPublisher;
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
                public void afterCommit() {
                    // табло читается заново после коммита (BoardPublisher), а не снимком до него
                    if (collected.values().stream().anyMatch(ids -> !ids.isEmpty())) {
                        boardPublisher.publish();
                    }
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
            Long paymentId = paymentRepository.findLastIdByOrderId(orderId);
            events.publishEvent(new WsEvent("/topic/orders/" + order.getPublicToken(),
                    OrderResponse.from(order, number, paymentId)));
            events.publishEvent(new WsEvent("/topic/cashier", StaffOrderResponse.from(order, number, paymentId)));
            // официанту — только заказы за столом его зала «принести к столу» («Заберу сам» — нет, AT-00 №14)
            boolean toWaiter = order.getHallId() != null && order.isServeToTable();
            for (VenueOrder venueOrder : order.getVenueOrders()) {
                // неоплаченный онлайн-заказ кухня и официант не видят: он ещё может не состояться
                // курс, который ещё не подан (HELD), — тоже: кухня увидит его после «Подать курс»
                if (venueOrderIds.contains(venueOrder.getId())
                        && venueOrder.getStatus() != VenueOrderStatus.AWAITING_PAYMENT
                        && venueOrder.getStatus() != VenueOrderStatus.HELD) {
                    KitchenTicket ticket = KitchenTicket.from(venueOrder, number);
                    events.publishEvent(new WsEvent("/topic/kitchen/" + venueOrder.getVenueId(), ticket));
                    if (toWaiter) {
                        events.publishEvent(new WsEvent("/topic/waiter/" + order.getHallId(), ticket));
                    }
                }
            }
        } catch (RuntimeException e) {
            log.error("WebSocket: не удалось собрать события заказа {}", orderId, e);
        }
    }
}
