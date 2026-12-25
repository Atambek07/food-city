package kg.foodcity.order.review;

import kg.foodcity.order.order.client.CoreClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Рейтинг точки → core (ТЗ §6.10 «рейтинг точки в меню», {@code PUT /internal/venues/{id}/rating}) после коммита и
 * асинхронно: недоступный core не ломает отзыв. Значение пересчитывается из БД при отправке, поэтому
 * параллельные отзывы не перетирают друг друга устаревшим числом.
 */
@Component
class RatingSync {

    private static final Logger log = LoggerFactory.getLogger(RatingSync.class);

    private final ReviewRepository reviews;
    private final CoreClient core;

    RatingSync(ReviewRepository reviews, CoreClient core) {
        this.reviews = reviews;
        this.core = core;
    }

    // shortcut: без повтора — сбой исправит следующий отзыв или скрытие; при частых сбоях — ретрай как deposit-paid
    // пул задан явно: с несколькими пулами (Telegram, Web Push) @Async без имени уходит в «поток на задачу»
    @Async("telegramExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRatingChanged(ReviewService.RatingChanged event) {
        try {
            ReviewRepository.Rating rating = reviews.rating(event.venueId());
            core.setVenueRating(event.venueId(), rating.avg(), rating.count());
        } catch (RuntimeException e) {
            log.warn("Рейтинг точки {} не отправлен в core: {}", event.venueId(), e.toString());
        }
    }
}
