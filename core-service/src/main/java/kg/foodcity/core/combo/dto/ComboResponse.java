package kg.foodcity.core.combo.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import kg.foodcity.core.common.i18n.LocalizedText;

/** Комбо (схема {@code Combo} core.yaml): у менеджера и в меню гостя. Блюда слота — id, названия берутся из меню. */
public record ComboResponse(
        Long id,
        Long venueId,
        LocalizedText name,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal price,
        @JsonFormat(pattern = "HH:mm") LocalTime activeFrom,
        @JsonFormat(pattern = "HH:mm") LocalTime activeTo,
        String imageUrl,
        List<Slot> slots) {

    public record Slot(Long id, LocalizedText name, int sortOrder, List<Long> dishIds) {

        public Slot withDishIds(List<Long> dishIds) {
            return new Slot(id, name, sortOrder, dishIds);
        }
    }

    public ComboResponse withSlots(List<Slot> slots) {
        return new ComboResponse(id, venueId, name, price, activeFrom, activeTo, imageUrl, slots);
    }
}
