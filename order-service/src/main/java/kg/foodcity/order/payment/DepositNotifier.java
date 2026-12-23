package kg.foodcity.order.payment;

import java.time.Clock;
import java.time.OffsetDateTime;
import kg.foodcity.order.order.client.CoreClient;
import kg.foodcity.order.order.client.CoreClient.DepositPaidResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Депозит брони оплачен → core {@code POST /internal/reservations/{id}/deposit-paid} (AT-10b, architecture.md §4
 * вызов 6). Отправляет только планировщик (раз в ⚠ {@code app.payment.deposit-notify-delay}, по умолчанию 10 с):
 * callback банка лишь ставит {@code PAID}, поток банка core не ждёт. Пачка до 20; неудача — бэкофф
 * ({@link PaymentService#recordDepositNotifyFailure}, бесконечно, далее раз в час), 409 отмены брони — возврат депозита.
 */
@Component
public class DepositNotifier {

    private static final Logger log = LoggerFactory.getLogger(DepositNotifier.class);

    private final CoreClient coreClient;
    private final PaymentService paymentService;
    private final PaymentRepository payments;
    private final Clock clock;

    public DepositNotifier(CoreClient coreClient, PaymentService paymentService, PaymentRepository payments,
            Clock clock) {
        this.coreClient = coreClient;
        this.paymentService = paymentService;
        this.payments = payments;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.payment.deposit-notify-delay:PT10S}")
    public void sendDue() {
        for (Long id : payments.findDueDepositNotifications(OffsetDateTime.now(clock))) {
            payments.findById(id).ifPresent(p -> notifyCore(p.getId(), p.getReservationId()));
        }
    }

    /** Без исключений наружу: сбой одного платежа не мешает остальным в пачке. */
    private void notifyCore(Long paymentId, Long reservationId) {
        try {
            DepositPaidResult result = coreClient.depositPaid(reservationId, paymentId);
            if (result == DepositPaidResult.ACCEPTED) {
                paymentService.markDepositNotified(paymentId);
                return;
            }
            if (result == DepositPaidResult.REJECTED) {
                paymentService.refundRejectedDeposit(paymentId);
                return;
            }
        } catch (RuntimeException e) {
            // например, банк не вернул деньги по 409: повторим по бэкоффу
            log.error("Депозит {} брони {}: не удалось обработать ответ core ({})", paymentId, reservationId,
                    e.toString());
        }
        paymentService.recordDepositNotifyFailure(paymentId);
    }
}
