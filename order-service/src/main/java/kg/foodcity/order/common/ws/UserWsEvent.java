package kg.foodcity.order.common.ws;

/**
 * Личное сообщение пользователю в {@code /user/queue/notifications} (ЛР 8). {@code user} — имя Principal сессии STOMP,
 * то есть {@code sub} JWT из CONNECT ({@link StompAuthInterceptor}). Как и {@link WsEvent}, уходит только после
 * коммита ({@link WsPublisher}); {@code payload} собирается заранее, в транзакции.
 */
public record UserWsEvent(String user, Object payload) {
}
