package kg.foodcity.order.review;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.ForbiddenException;
import kg.foodcity.order.common.error.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Отзывы (ТЗ §6.10 [Э2], AT-14b-reviews): клиент — на подзаказ своего завершённого заказа, один раз; менеджер
 * отвечает на отзывы своей точки; админ скрывает. После каждого изменения, влияющего на рейтинг, —
 * {@link RatingChanged}: рейтинг уходит в core после коммита ({@link RatingSync}).
 */
@Service
@Transactional
public class ReviewService {

    private final ReviewRepository reviews;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public ReviewService(ReviewRepository reviews, ApplicationEventPublisher events, Clock clock) {
        this.reviews = reviews;
        this.events = events;
        this.clock = clock;
    }

    public ReviewResponse create(long customerId, long venueOrderId, int stars, String text) {
        ReviewRepository.Target target = reviews.target(venueOrderId)
                .orElseThrow(() -> new NotFoundException("Подзаказ не найден"));
        if (target.customerId() == null || target.customerId() != customerId) {
            throw new ForbiddenException("Отзыв можно оставить только на свой заказ");
        }
        if (!"COMPLETED".equals(target.orderStatus()) || !"HANDED_OVER".equals(target.venueOrderStatus())) {
            throw new ConflictException("Отзыв можно оставить после завершения заказа");
        }
        ReviewResponse review = reviews.insert(venueOrderId, target, customerId, stars, blankToNull(text))
                .orElseThrow(() -> new ConflictException("На этот заказ отзыв уже оставлен"));
        events.publishEvent(new RatingChanged(target.venueId()));
        return review;
    }

    @Transactional(readOnly = true)
    public List<ReviewResponse> byVenue(long venueId, boolean withHidden) {
        return reviews.byVenue(venueId, withHidden);
    }

    public ReviewResponse reply(long id, long managerVenueId, String reply) {
        ReviewResponse review = find(id);
        if (review.venueId() != managerVenueId) {
            throw new ForbiddenException("Это отзыв другой точки");
        }
        return reviews.reply(id, reply.strip(), OffsetDateTime.now(clock));
    }

    public ReviewResponse setHidden(long id, boolean hidden) {
        ReviewResponse review = find(id);
        ReviewResponse changed = reviews.setHidden(id, hidden);
        if (review.hidden() != hidden) {
            events.publishEvent(new RatingChanged(review.venueId()));
        }
        return changed;
    }

    private ReviewResponse find(long id) {
        return reviews.find(id).orElseThrow(() -> new NotFoundException("Отзыв не найден"));
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    /** Рейтинг точки нужно пересчитать и отправить в core. */
    public record RatingChanged(long venueId) {
    }
}
