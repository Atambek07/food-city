package kg.foodcity.order.payment;

/**
 * Статус платежа изменился. Публикуется внутри транзакции, поэтому слушатели для core (уведомление о депозите,
 * AT-10) и для WS ({@code /topic/payments/{id}}, после AT-05) должны быть
 * {@code @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)}: обычный {@code @EventListener}
 * сработает до коммита и сообщит об изменении, которое ещё может откатиться.
 * {@code orderId} или {@code reservationId} — ровно одно не null.
 */
public record PaymentStatusChanged(Long paymentId, Long orderId, Long reservationId, Payment.Status status) {
}
