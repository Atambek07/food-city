package kg.foodcity.order.order;

import java.util.List;

/**
 * Заказ изменился в текущей транзакции: создан, оплачен, подзаказ сменил статус, позиция цеха готова.
 * {@code venueOrderIds} — подзаказы, чьи карточки нужно обновить на кухне (пустой список — только страница гостя).
 * {@link OrderWsNotifier} собирает все события транзакции и перед коммитом готовит сообщения.
 */
public record OrderChangedEvent(Long orderId, List<Long> venueOrderIds) {
}
