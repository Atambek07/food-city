package kg.foodcity.order.order;

/**
 * Заказ или его подзаказ изменился в текущей транзакции: создан, сменил статус, позиция цеха готова.
 * {@link OrderWsNotifier} перед коммитом собирает из него сообщения для гостя и кухни.
 */
public record OrderChangedEvent(Long orderId) {
}
