package kg.foodcity.core.hall.dto;

import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.hall.Hall;

/**
 * Зал в ответе API (схема {@code Hall} из контракта BK-03). Имена компонентов = имена полей JSON.
 * Тот же объект вложен в публичный ответ стола ({@code TablePublicResponse.hall}).
 */
public record HallResponse(Long id, LocalizedText name, short floor, boolean bookable) {

    /** Маппинг entity → DTO в одном месте: добавили колонку — правим только здесь. */
    public static HallResponse from(Hall hall) {
        return new HallResponse(
                hall.getId(),
                new LocalizedText(hall.getNameKg(), hall.getNameRu()),
                hall.getFloor(),
                hall.isBookable());
    }
}
