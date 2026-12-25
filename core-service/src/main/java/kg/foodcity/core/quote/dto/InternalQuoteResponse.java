package kg.foodcity.core.quote.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.util.List;
import kg.foodcity.core.category.Station;
import kg.foodcity.core.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.core.common.i18n.LocalizedText;

/**
 * Ответ {@code POST /internal/quote} (схема {@code InternalQuoteResponse} core.yaml): снимок позиций для заказа
 * (ADR 0005), точки с флагом «работает в момент at», стол из QR и ошибки по позициям ({@code items[i]}).
 * Позиции с ошибкой в {@code items} не попадают.
 */
public record InternalQuoteResponse(List<QuotedItem> items, List<QuotedVenue> venues, QuotedTable table,
        List<FieldError> errors) {

    /**
     * {@code station = null} у Напитков — бар выбирает order по этажу стола. У блюда из комбо {@code combo} — комбо, в
     * которое оно входит; позиции одного комбо идут подряд с одним {@code index}, цена комбо — у первой.
     */
    public record QuotedItem(int index, Long dishId, Long venueId, LocalizedText name, Station station,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal unitPrice, int prepMinutes,
            List<QuotedModifier> modifiers, QuotedCombo combo) {
    }

    public record QuotedCombo(Long comboId, LocalizedText name) {
    }

    public record QuotedModifier(LocalizedText groupName, LocalizedText optionName,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal priceDelta) {
    }

    public record QuotedVenue(Long venueId, LocalizedText name, boolean openAt) {
    }

    public record QuotedTable(Long tableId, String number, Long hallId, int floor) {
    }
}
