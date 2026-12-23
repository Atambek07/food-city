package kg.foodcity.order.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.generics.TelegramClient;

/**
 * Отправка {@link TgMessage} в Telegram после коммита и в отдельном потоке (ТЗ §12): медленный или упавший Telegram
 * не задерживает и не откатывает смену статуса. Ошибка только пишется в лог. Без {@code TELEGRAM_BOT_TOKEN} клиента
 * нет — бот выключен, сообщения молча пропускаются.
 */
@Component
public class TelegramSender {

    private static final Logger log = LoggerFactory.getLogger(TelegramSender.class);

    private final ObjectProvider<TelegramClient> client;

    public TelegramSender(ObjectProvider<TelegramClient> client) {
        this.client = client;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void send(TgMessage message) {
        TelegramClient telegram = client.getIfAvailable();
        if (telegram == null) {
            return;
        }
        try {
            telegram.execute(SendMessage.builder().chatId(String.valueOf(message.chatId())).text(message.text())
                    .build());
        } catch (Exception e) {
            // TelegramApiException, таймаут, сеть: гость не получит это сообщение, но заказ не страдает
            log.warn("Telegram: не удалось отправить сообщение в чат {}", message.chatId(), e);
        }
    }
}
