package kg.foodcity.order.order;

import java.time.Clock;
import java.time.OffsetDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Выпуск предзаказов на кухню (ТЗ С3, §10 {@code SCHEDULED → NEW}, AT-09a): подзаказ уходит в
 * «время заказа − время готовки своей точки» (решение AT-00 №26), так что плов и пицца к 13:00 готовы вместе.
 * Неоплаченный онлайн-предзаказ в {@code AWAITING_PAYMENT} сюда не попадает — он ждёт оплаты или автоотмены.
 * Каждый подзаказ — своя транзакция: сбой одного не мешает остальным; повторный или параллельный запуск
 * безопасен — статус перепроверяется под блокировкой заказа.
 */
@Component
public class PreorderReleaseScheduler {

    private static final Logger log = LoggerFactory.getLogger(PreorderReleaseScheduler.class);

    private final VenueOrderRepository venueOrders;
    private final OrderStatusService statusService;
    private final Clock clock;
    private final TransactionTemplate tx;

    public PreorderReleaseScheduler(VenueOrderRepository venueOrders, OrderStatusService statusService, Clock clock,
            PlatformTransactionManager txManager) {
        this.venueOrders = venueOrders;
        this.statusService = statusService;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
    }

    // shortcut: точность — период проверки (по умолчанию 1 мин), для кухни этого хватает
    @Scheduled(fixedDelayString = "${app.preorder.release-check-delay:PT1M}")
    public void releaseDuePreorders() {
        releaseDue(OffsetDateTime.now(clock));
    }

    /** Выпускает всё, чему пора к моменту {@code now}; отдельный метод — для тестов с фиксированным временем. */
    public void releaseDue(OffsetDateTime now) {
        for (Long id : venueOrders.findDuePreorderIds(now)) {
            try {
                tx.executeWithoutResult(status -> statusService.releaseIfScheduled(id, OrderStatusService.SYSTEM));
            } catch (RuntimeException e) {
                log.error("Выпуск предзаказа {} на кухню не удался, повторим при следующем запуске", id, e);
            }
        }
    }
}
