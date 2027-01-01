package kg.foodcity.order.notify;

import kg.foodcity.order.common.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;
import org.telegram.telegrambots.meta.generics.TelegramClient;

/**
 * Отправка {@link TgMessage} в Telegram после коммита, в своём ограниченном пуле {@code telegramExecutor} (ТЗ §12):
 * медленный или упавший Telegram не задерживает и не откатывает смену статуса. Без {@code TELEGRAM_BOT_TOKEN}
 * клиента нет — бот выключен, сообщения молча пропускаются.
 * <p>
 * Ошибки: 403 (гость заблокировал бота) — подписки чата удаляются; 429 и прочие — warn. В лог идут только класс и
 * текст исключения без стека, chat_id замаскирован, токен вырезан из текста.
 */
@Component
public class TelegramSender {

    private static final Logger log = LoggerFactory.getLogger(TelegramSender.class);

    private final ObjectProvider<TelegramClient> client;
    private final TgSubscriptionRepository subscriptions;
    private final String token;

    @Autowired
    public TelegramSender(ObjectProvider<TelegramClient> client, TgSubscriptionRepository subscriptions,
            AppProperties app) {
        this(client, subscriptions, app.telegram().token() != null ? app.telegram().token() : "");
    }

    /** Токен напрямую — для тестов. */
    public TelegramSender(ObjectProvider<TelegramClient> client, TgSubscriptionRepository subscriptions, String token) {
        this.client = client;
        this.subscriptions = subscriptions;
        this.token = token;
    }

    @Async("telegramExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void send(TgMessage message) {
        TelegramClient telegram = client.getIfAvailable();
        if (telegram == null) {
            return;
        }
        try {
            SendMessage.SendMessageBuilder<?, ?> send = SendMessage.builder().chatId(String.valueOf(message.chatId()))
                    .text(message.text());
            if (!message.buttons().isEmpty()) {
                send.replyMarkup(InlineKeyboardMarkup.builder().keyboard(message.buttons().stream()
                        .map(b -> new InlineKeyboardRow(InlineKeyboardButton.builder().text(b.text()).url(b.url())
                                .build()))
                        .toList()).build());
            }
            telegram.execute(send.build());
        } catch (TelegramApiRequestException e) {
            Integer code = e.getErrorCode();
            if (code != null && code == 403) {
                int removed = subscriptions.deleteByChat(message.chatId());
                log.info("Telegram: чат {} заблокировал бота, удалено подписок: {}", mask(message.chatId()), removed);
            } else if (code != null && code == 429) {
                log.warn("Telegram: лимит запросов (429), сообщение в чат {} не отправлено", mask(message.chatId()));
            } else {
                warn(message, e);
            }
        } catch (Exception e) {
            // TelegramApiException, таймаут, сеть: гость не получит это сообщение, но заказ не страдает
            warn(message, e);
        }
    }

    private void warn(TgMessage message, Exception e) {
        log.warn("Telegram: не удалось отправить в чат {}: {}", mask(message.chatId()), describe(e, token));
    }

    /** Класс и текст исключения (и причины) без стека; токен бота, если вдруг попал в текст, вырезается. */
    static String describe(Throwable e, String token) {
        StringBuilder text = new StringBuilder(e.getClass().getSimpleName()).append(": ").append(e.getMessage());
        if (e.getCause() != null && e.getCause() != e) {
            text.append(" (").append(e.getCause().getClass().getSimpleName()).append(": ")
                    .append(e.getCause().getMessage()).append(')');
        }
        String result = text.toString();
        return token == null || token.isBlank() ? result : result.replace(token, "***");
    }

    /** chat_id в логе — только последние 3 цифры. */
    static String mask(long chatId) {
        String id = String.valueOf(chatId);
        return "***" + id.substring(Math.max(0, id.length() - 3));
    }
}
