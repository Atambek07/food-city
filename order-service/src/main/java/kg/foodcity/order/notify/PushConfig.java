package kg.foodcity.order.notify;

import java.security.GeneralSecurityException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Web Push (ТЗ §12 [Э2]): шлюз есть, только если заданы {@code VAPID_PUBLIC_KEY} и {@code VAPID_PRIVATE_KEY};
 * без них сервис работает, уведомления в браузер не уходят ({@link PushSender} молчит), кнопки на фронте нет.
 */
@Configuration
class PushConfig {

    private static final Logger log = LoggerFactory.getLogger(PushConfig.class);

    @Bean
    @ConditionalOnExpression("!'${app.push.public-key:}'.isBlank() and !'${app.push.private-key:}'.isBlank()")
    PushGateway webPushGateway(@Value("${app.push.public-key}") String publicKey,
            @Value("${app.push.private-key}") String privateKey,
            @Value("${app.push.subject}") String subject) throws GeneralSecurityException {
        return new WebPushGateway(publicKey, privateKey, subject);
    }

    /** Свой пул: медленный сервис браузера не мешает Telegram и запросам. Переполнено — уведомление выбрасываем. */
    @Bean
    ThreadPoolTaskExecutor pushExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("push-");
        executor.setRejectedExecutionHandler((task, pool) ->
                log.warn("Web Push: очередь отправки переполнена (500), уведомление выброшено"));
        return executor;
    }
}
