package kg.foodcity.order.notify;

/** Web Push одному браузеру. Публикуется событием: в транзакции уходит только после коммита ({@link PushSender}). */
public record PushMessage(PushTarget target, String payload) {
}
