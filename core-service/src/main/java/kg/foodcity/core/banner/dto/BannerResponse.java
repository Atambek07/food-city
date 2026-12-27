package kg.foodcity.core.banner.dto;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import kg.foodcity.core.banner.Banner;
import kg.foodcity.core.common.i18n.LocalizedText;

/**
 * Баннер в ответе API (схема {@code Banner} в контракте BK-11). Время отдаём по Бишкеку ({@code +06:00}),
 * как бы его ни прислал админ: в БД хранится момент времени (timestamptz), без пояса.
 */
public record BannerResponse(
        Long id,
        LocalizedText title,
        String imageUrl,
        String link,
        OffsetDateTime startsAt,
        OffsetDateTime endsAt,
        int sortOrder) {

    /** Маппинг entity → DTO в одном месте; {@code zone} — пояс бина Clock (Asia/Bishkek). */
    public static BannerResponse from(Banner banner, ZoneId zone) {
        return new BannerResponse(
                banner.getId(),
                new LocalizedText(banner.getTitleKg(), banner.getTitleRu()),
                banner.getImageUrl(),
                banner.getLink(),
                inZone(banner.getStartsAt(), zone),
                inZone(banner.getEndsAt(), zone),
                banner.getSortOrder());
    }

    private static OffsetDateTime inZone(OffsetDateTime time, ZoneId zone) {
        return time == null ? null : time.atZoneSameInstant(zone).toOffsetDateTime();
    }
}
