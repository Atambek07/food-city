package kg.foodcity.order.notify;

/** Куда слать Web Push: адрес сервиса браузера и ключи шифрования из PushSubscription.toJSON(). */
public record PushTarget(long id, String endpoint, String p256dh, String auth) {
}
