package kg.foodcity.core.booking.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import kg.foodcity.core.common.i18n.LocalizedText;

/** Создание и изменение зоны (схема {@code ZoneRequest}). Столы в зону добавляются через {@code zoneId} стола. */
public record ZoneRequest(
        @NotNull(message = "Укажите зал") Long hallId,
        @NotNull(message = "Укажите название") @Valid LocalizedText name,
        @NotNull(message = "Укажите вместимость") @Min(value = 1, message = "Вместимость — от 1") Integer capacity) {
}
