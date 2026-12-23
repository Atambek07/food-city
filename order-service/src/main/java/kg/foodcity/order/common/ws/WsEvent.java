package kg.foodcity.order.common.ws;

/**
 * Сообщение в топик STOMP. Публикуется обычным {@code ApplicationEventPublisher.publishEvent(...)} внутри транзакции,
 * а уходит клиентам только после её коммита ({@link WsPublisher}); при откате не уходит. {@code payload} собирается
 * заранее, в транзакции: после коммита ленивые связи сущностей уже не прочитать.
 * <p>
 * Пример (оплата, AT-06): {@code events.publishEvent(new WsEvent("/topic/payments/" + id, PaymentResponse.from(p)))}.
 */
public record WsEvent(String destination, Object payload) {
}
