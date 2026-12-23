package kg.foodcity.core.booking;

import kg.foodcity.core.booking.client.OrderClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger log = LoggerFactory.getLogger(ReservationNotifier.class);

    private final OrderClient orderClient;
    private final ReservationService reservationService;

    public ReservationNotifier(OrderClient orderClient, ReservationService reservationService) {
        this.orderClient = orderClient;
        this.reservationService = reservationService;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(ReservationChanged e) {
        // два независимых шага: сбой одного не отменяет другой (M3)
        if (e.preorderCancelPending()) {
            try {
                reservationService.runPreorderCancel(e.reservationId());
            } catch (RuntimeException ex) {
                log.warn("Бронь {}: отмена предзаказа не прошла, повторит планировщик: {}", e.reservationId(),
                        ex.getMessage());
            }
        }
        try {
            orderClient.notify(new OrderClient.NotifyRequest(e.token(), e.customerId(), e.event(), e.status().name(),
                    e.lang()));
        } catch (RuntimeException ex) {
            log.warn("Бронь {}: уведомление не отправлено: {}", e.reservationId(), ex.getMessage());
        }
    }
}
