package kg.foodcity.core.table.dto;

import java.math.BigDecimal;
import kg.foodcity.core.table.DiningTable;
import kg.foodcity.core.table.SeatType;
import kg.foodcity.core.table.TableShape;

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
        boolean active,
        SeatType seatType,
        TableShape shape,
        BigDecimal x,
        BigDecimal y,
        int rotation,
        BigDecimal width,
        BigDecimal height,
        boolean demo, long version) {

    /** Маппинг entity → DTO в одном месте: добавили колонку — правим только здесь. */
    public static TableResponse from(DiningTable table) {
        return new TableResponse(
                table.getId(),
                table.getHallId(),
                table.getNumber(),
                table.getCapacity(),
                table.getQrToken(),
                table.isBookable(),
                table.getZoneId(),
                table.isActive(),
                table.getSeatType(),
                table.getShape(),
                table.getPosX(),
                table.getPosY(),
                table.getRotation(),
                table.getWidth(),
                table.getHeight(),
                table.isDemo(), table.getVersion());
    }
}
