package kg.foodcity.core.table.dto;

import kg.foodcity.core.hall.dto.HallResponse;
import kg.foodcity.core.table.DiningTable;

/**
 * Стол для гостя, который отсканировал QR (схема {@code TablePublic} из контракта BK-03).
 * Без qrToken (гость его и так знает, а в логах и кэшах он лишний) и без служебных флагов bookable/active.
 */
public record TablePublicResponse(Long id, String number, int capacity, HallResponse hall) {

    public static TablePublicResponse from(DiningTable table, HallResponse hall) {
        return new TablePublicResponse(table.getId(), table.getNumber(), table.getCapacity(), hall);
    }
}
