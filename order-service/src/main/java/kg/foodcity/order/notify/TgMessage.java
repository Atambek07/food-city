package kg.foodcity.order.notify;

import java.util.List;

/**
 * Сообщение гостю в Telegram, с инлайн-кнопками-ссылками или без. Публикуется событием: в транзакции уходит только
 * после коммита, вне её — сразу ({@link TelegramSender}).
 */
public record TgMessage(long chatId, String text, List<Button> buttons) {

    public TgMessage(long chatId, String text) {
        this(chatId, text, List.of());
    }

    /** Кнопка под сообщением, открывает ссылку. */
    public record Button(String text, String url) {
    }
}
