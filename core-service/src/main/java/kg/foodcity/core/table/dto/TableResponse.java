package kg.foodcity.core.table.dto;

import kg.foodcity.core.table.DiningTable;

/**
 * Стол в ответе админки (схема {@code Table} из контракта BK-03): с qrToken, чтобы админ мог напечатать QR.
 * Гостю отдаётся другой объект — {@link TablePublicResponse}, без токена и служебных флагов.
 */
public record TableResponse(
        Long id,
        Long hallId,
        String number,
        int capacity,
        String qrToken,
        boolean bookable,
        Long zoneId,
        boolean active) {

    /** Маппинг entity → DTO в одном месте: добавили колонку — правим только здесь. */
    public static TableResponse from(DiningTable table) {
        return new TableResponse(
                table.getId(),
                table.getHallId(),
                table.getNumber(),
                table.getCapacity(),
                table.getQrToken(),
                table.isBookable(),
                // shortcut: зон ещё нет (zone_id — AT-10), поэтому всегда null
                null,
                table.isActive());
    }
}
