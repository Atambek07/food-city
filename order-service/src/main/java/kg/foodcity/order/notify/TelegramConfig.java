package kg.foodcity.order.notify;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.meta.generics.TelegramClient;

/**
 * Telegram-бот включается только с токеном из env ({@code TELEGRAM_BOT_TOKEN}): пустой или {@code change-me} из
 * {@code .env.example} — бина клиента и long polling нет, сервис работает без бота ({@link TelegramSender} молчит).
 * {@code @EnableAsync} — для отправки в отдельном потоке (пул задач Spring Boot по умолчанию).
 */
@Configuration
@EnableAsync
class TelegramConfig {

    static final String ENABLED = "!'${app.telegram.token:}'.isBlank() and '${app.telegram.token:}' != 'change-me'";

    @Bean
    @ConditionalOnExpression(ENABLED)
    TelegramClient telegramClient(@Value("${app.telegram.token}") String token) {
        return new OkHttpTelegramClient(token);
    }

    /** Long polling: поток библиотеки забирает обновления и отдаёт их {@link TelegramBot}; закрывается со Spring. */
    @Bean(destroyMethod = "close")
    @ConditionalOnExpression(ENABLED)
    TelegramBotsLongPollingApplication telegramLongPolling(@Value("${app.telegram.token}") String token,
            TelegramBot bot) throws Exception {
        TelegramBotsLongPollingApplication application = new TelegramBotsLongPollingApplication();
        application.registerBot(token, bot);
        return application;
    }
}
