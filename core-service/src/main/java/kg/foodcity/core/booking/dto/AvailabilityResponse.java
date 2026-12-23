package kg.foodcity.core.booking.dto;

import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.core.table.DiningTable;

/**
 * Свободные столы и зоны на интервал (схема {@code Availability}). Стол — без {@code qrToken}: это секрет QR на
 * столе, по нему заказывают «за стол», гостю брони он не нужен.
 */
public record AvailabilityResponse(OffsetDateTime startsAt, OffsetDateTime endsAt, List<FreeTable> tables,
        List<ZoneResponse> zones) {

    /** Схема {@code BookableTable}. */
    public record FreeTable(Long id, Long hallId, String number, int capacity, Long zoneId) {

        public static FreeTable from(DiningTable t) {
            return new FreeTable(t.getId(), t.getHallId(), t.getNumber(), t.getCapacity(), t.getZoneId());
        }
    }
}
