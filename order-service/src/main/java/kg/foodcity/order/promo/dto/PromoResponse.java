package kg.foodcity.order.promo.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import kg.foodcity.order.promo.Promo;

/** Схема {@code Promo} в order.yaml. */
public record PromoResponse(
        Long id,
        String code,
        Promo.Type type,
        BigDecimal value,
        BigDecimal minTotal,
        OffsetDateTime startsAt,
        OffsetDateTime endsAt,
        Integer usageLimit,
        Integer perPhoneLimit,
        Promo.Scope scope,
        Long venueId,
        boolean active,
        int usedCount,
        long version) {

    public static PromoResponse from(Promo p) {
        return new PromoResponse(p.getId(), p.getCode(), p.getType(), p.getValue(), p.getMinTotal(),
                p.getStartsAt(), p.getEndsAt(), p.getUsageLimit(), p.getPerPhoneLimit(), p.getScope(),
                p.getVenueId(), p.isActive(), p.getUsedCount(), p.getVersion());
    }
}
