package kg.foodcity.order.payment;

import kg.foodcity.order.order.client.CoreClient;
import kg.foodcity.order.order.client.CoreClient.DepositPaidResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Депозит брони оплачен → core {@code POST /internal/reservations/{id}/deposit-paid} (AT-10b, architecture.md §4
 * вызов 6). Первая попытка — сразу после коммита callback банка; core недоступен — планировщик повторяет, пока
 * {@code payment.deposit_notified_at} пуст. 409 (бронь отменена, платёж чужой) — возврат депозита.
 */
@Component
public class DepositNotifier {

    private static final Logger log = LoggerFactory.getLogger(DepositNotifier.class);

    private final CoreClient coreClient;
    private final PaymentService paymentService;
    private final PaymentRepository payments;

    public DepositNotifier(CoreClient coreClient, PaymentService paymentService, PaymentRepository payments) {
        this.coreClient = coreClient;
        this.paymentService = paymentService;
        this.payments = payments;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPaymentStatusChanged(PaymentStatusChanged event) {
        if (event.reservationId() != null && event.status() == Payment.Status.PAID) {
            notifyCore(event.paymentId(), event.reservationId());
        }
    }

    @Scheduled(fixedDelayString = "${app.payment.deposit-notify-delay:PT1M}")
    public void retryUnnotified() {
        for (Long id : payments.findUnnotifiedPaidDepositIds()) {
            payments.findById(id).ifPresent(p -> notifyCore(p.getId(), p.getReservationId()));
        }
    }

    /** Без исключений наружу: callback банка уже закоммичен, сбой здесь — только повтор позже. */
    void notifyCore(Long paymentId, Long reservationId) {
        try {
            DepositPaidResult result = coreClient.depositPaid(reservationId, paymentId);
            if (result == DepositPaidResult.ACCEPTED) {
                paymentService.markDepositNotified(paymentId);
            } else if (result == DepositPaidResult.REJECTED) {
                paymentService.refundRejectedDeposit(paymentId);
            }
        } catch (RuntimeException e) {
            // например, банк не вернул деньги: повторим всё целиком при следующем запуске
            log.error("Депозит {} брони {}: не удалось обработать ответ core ({}), повторим", paymentId, reservationId,
                    e.toString());
        }
    }
}
