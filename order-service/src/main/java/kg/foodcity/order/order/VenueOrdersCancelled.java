package kg.foodcity.order.order;

import java.util.List;

/**
 * Подзаказы отменены (гость, кухня, касса или автоотмена). Публикуется внутри транзакции отмены, заказ уже
 * заблокирован; слушатель оплаты (AT-06) в той же транзакции возвращает деньги или закрывает ждущий платёж.
 */
public record VenueOrdersCancelled(Long orderId, List<Long> venueOrderIds) {
}
