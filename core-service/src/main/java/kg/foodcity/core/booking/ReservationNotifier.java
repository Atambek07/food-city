package kg.foodcity.core.booking;

import kg.foodcity.core.booking.client.OrderClient;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * После коммита: уведомление гостя через order {@code POST /internal/notify} и отмена предзаказа отменённой брони.
 * До коммита не шлём — при откате гость получил бы уведомление о том, чего не было. {@code @Async}: запрос
 * гостя/кассы не ждёт order (M2); сбой order не ломает бронь — OrderClient пишет его в лог.
 */
@Component
public class ReservationNotifier {

    private final OrderClient orderClient;

    public ReservationNotifier(OrderClient orderClient) {
        this.orderClient = orderClient;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(ReservationChanged e) {
        if (e.preorderToCancel() != null) {
            orderClient.cancelPreorder(e.preorderToCancel(), e.reservationId(), e.cancelReason());
        }
        orderClient.notify(new OrderClient.NotifyRequest(e.token(), e.customerId(), e.event(), e.status().name(),
                e.lang()));
    }
}
