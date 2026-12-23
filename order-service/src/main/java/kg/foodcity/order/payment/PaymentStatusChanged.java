package kg.foodcity.order.payment;

/**
 * Статус платежа изменился. Публикуется внутри транзакции: слушатель WebSocket ({@code /topic/payments/{id}},
 * подключат после AT-05) и уведомление core о депозите (AT-10) должны слушать
 * {@code @TransactionalEventListener(phase = AFTER_COMMIT)}, чтобы не сообщить об откатившемся изменении.
 * {@code orderId} или {@code reservationId} — ровно одно не null.
 */
public record PaymentStatusChanged(Long paymentId, Long orderId, Long reservationId, Payment.Status status) {
}
