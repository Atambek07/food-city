package kg.foodcity.order.order;

/**
 * Переход статуса в текущей транзакции (то же, что строка {@code status_history}): подзаказа
 * ({@code venueOrderId} задан) или заказа ({@code venueOrderId = null}). Слушают уведомления гостю (Telegram, AT-11).
 */
public record StatusChangedEvent(Long orderId, Long venueOrderId, String toStatus) {
}
