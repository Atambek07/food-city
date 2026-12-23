package kg.foodcity.core.booking.dto;

import java.util.List;
import kg.foodcity.core.booking.Zone;
import kg.foodcity.core.common.i18n.LocalizedText;

/** Зона в ответе (схема {@code Zone}): с id столов, которые в неё входят. */
public record ZoneResponse(Long id, Long hallId, LocalizedText name, int capacity, List<Long> tableIds) {

    public static ZoneResponse from(Zone zone, List<Long> tableIds) {
        return new ZoneResponse(zone.getId(), zone.getHallId(), new LocalizedText(zone.getNameKg(), zone.getNameRu()),
                zone.getCapacity(), tableIds);
    }
}
