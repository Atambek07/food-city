package kg.foodcity.order.notify;

import java.util.List;
import java.util.stream.Stream;
import kg.foodcity.order.order.Lang;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.telegram.telegrambots.meta.api.methods.commands.SetMyCommands;
import org.telegram.telegrambots.meta.api.objects.commands.BotCommand;
import java.time.Duration;
import kg.foodcity.order.common.config.AppProperties;
import okhttp3.OkHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.meta.generics.TelegramClient;

/**
 * Telegram-бот включается только с токеном из env ({@link TelegramEnabled}); без него бина клиента и long polling
 * нет, сервис работает без бота ({@link TelegramSender} молчит).
 * <p>
 * Long polling — только один экземпляр order-service на токен: второй получит от Telegram 409 Conflict. Для
 * второго экземпляра (или отладки рядом с продом) — {@code app.telegram.polling.enabled=false}: отправка работает,
 * {@code /start} не принимается.
 */
@Configuration
@EnableAsync
class TelegramConfig {

    private static final Logger log = LoggerFactory.getLogger(TelegramConfig.class);

    /**
     * Свой ограниченный пул отправки: медленный Telegram не съест общий пул и память. Очередь переполнена —
     * сообщение выбрасывается с warn (уведомление не критично, статус уже сохранён).
     */
    @Bean
    ThreadPoolTaskExecutor telegramExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("telegram-");
        executor.setRejectedExecutionHandler((task, pool) ->
                log.warn("Telegram: очередь отправки переполнена (500), сообщение выброшено"));
        return executor;
    }

    /** Отправка с явными таймаутами: подключение 5 с, ответ 10 с. */
    @Bean
    @Conditional(TelegramEnabled.class)
    TelegramClient telegramClient(AppProperties app) {
        String token = app.telegram().token();
        OkHttpClient http = new OkHttpClient.Builder()
                .connectTimeout(Duration.ofSeconds(5))
                .readTimeout(Duration.ofSeconds(10))
                .build();
        return new OkHttpTelegramClient(http, token);
    }

    /**
     * Меню команд бота на двух языках (русский по умолчанию, кыргызский — у кого Telegram на кыргызском): список в
     * коде, а не только в @BotFather, чтобы не расходился с тем, что бот умеет. Ошибка — только в лог.
     */
    @Bean
    @Conditional(TelegramEnabled.class)
    ApplicationListener<ApplicationReadyEvent> telegramCommands(TelegramClient client, TelegramTexts texts,
            AppProperties app) {
        return event -> {
            for (Lang lang : Lang.values()) {
                List<BotCommand> commands = Stream.of("status", "help", "stop")
                        .map(c -> new BotCommand(c, texts.get(lang, "tg.command." + c))).toList();
                SetMyCommands.SetMyCommandsBuilder<?, ?> request = SetMyCommands.builder().commands(commands);
                if (lang == Lang.kg) {
                    request.languageCode("ky");
                }
                try {
                    client.execute(request.build());
                } catch (Exception e) {
                    log.warn("Telegram: меню команд ({}) не обновлено: {}", lang,
                            TelegramSender.describe(e, app.telegram().token()));
                }
            }
        };
    }

    /**
     * Long polling: поток библиотеки забирает обновления и отдаёт их {@link TelegramBot}; закрывается со Spring.
     * Ошибка регистрации не роняет сервис: лог и работа без приёма команд.
     */
    @Bean(destroyMethod = "close")
    @Conditional(TelegramEnabled.class)
    @ConditionalOnProperty(name = "app.telegram.polling.enabled", havingValue = "true", matchIfMissing = true)
    TelegramBotsLongPollingApplication telegramLongPolling(AppProperties app, TelegramBot bot) {
        String token = app.telegram().token();
        TelegramBotsLongPollingApplication application = new TelegramBotsLongPollingApplication();
        try {
            application.registerBot(token, bot);
        } catch (Exception e) {
            log.error("Telegram: бот не запущен, работаем без него: {}", TelegramSender.describe(e, token));
        }
        return application;
    }
}
