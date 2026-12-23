package kg.foodcity.order.notify;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Чистка подписок (по ревью AT-11): старше ⚠ {@code telegram.subscription.retention} (30 дней), на завершённые и
 * отменённые заказы старше суток; ключи дедупа {@code /internal/notify} старше двух суток.
 */
@Component
public class TgSubscriptionCleanup {

    private static final Logger log = LoggerFactory.getLogger(TgSubscriptionCleanup.class);

    private final TgSubscriptionRepository subscriptions;
    private final SettingService settings;
    private final Clock clock;

    TgSubscriptionCleanup(TgSubscriptionRepository subscriptions, SettingService settings, Clock clock) {
        this.subscriptions = subscriptions;
        this.settings = settings;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.telegram.cleanup-delay:PT1H}")
    public void cleanup() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        int old = subscriptions.deleteCreatedBefore(now.minus(settings.getDuration(SettingKey.TELEGRAM_SUBSCRIPTION_RETENTION)));
        int finished = subscriptions.deleteFinishedOrders(now.minus(Duration.ofDays(1)));
        subscriptions.forgetNotifyBefore(now.minus(Duration.ofDays(2)));
        if (old + finished > 0) {
            log.info("Telegram: удалено подписок — по сроку {}, завершённых заказов {}", old, finished);
        }
    }
}
