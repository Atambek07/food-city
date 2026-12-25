package kg.foodcity.order.review;

import java.time.OffsetDateTime;

/** Схема {@code Review}; {@code hidden} — для админа и менеджера (в публичной ленте всегда false). */
public record ReviewResponse(Long id, Long venueOrderId, Long venueId, int stars, String text, String reply,
        boolean hidden, OffsetDateTime createdAt) {
}
