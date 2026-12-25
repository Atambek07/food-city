package kg.foodcity.order.notify;

/**
 * Отправка одного Web Push (VAPID + aes128gcm). Возвращает HTTP-код сервиса браузера: 201 — принято,
 * 404/410 — подписки больше нет. Ошибка сети — исключение. Реализация — {@link WebPushGateway}.
 */
public interface PushGateway {

    int send(PushTarget target, String payload) throws Exception;
}
