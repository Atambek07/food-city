package kg.foodcity.order.notify;

/**
 * Сообщение гостю в Telegram. Публикуется событием: в транзакции уходит только после коммита, вне её — сразу
 * ({@link TelegramSender}).
 */
public record TgMessage(long chatId, String text) {
}
