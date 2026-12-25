package kg.foodcity.order.order.client;

import java.math.BigDecimal;
import java.util.List;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.Station;

/**
 * Ответ {@code POST /internal/quote} (схема {@code InternalQuoteResponse} в core.yaml): снимок позиций для заказа,
 * точки с флагом «работает в момент at», стол из QR и ошибки по позициям ({@code items[i]}).
 */
public record InternalQuoteResponse(List<QuotedItem> items, List<QuotedVenue> venues, QuotedTable table,
        List<FieldError> errors) {

    public InternalQuoteResponse {
        items = items == null ? List.of() : items;
        venues = venues == null ? List.of() : venues;
        errors = errors == null ? List.of() : errors;
    }

    /** Позиция корзины с индексом из запроса; {@code station = null} у Напитков — бар выбирает order. */
    public record QuotedItem(int index, Long dishId, Long venueId, LocalizedText name, Station station,
            BigDecimal unitPrice, int prepMinutes, List<QuotedModifier> modifiers, QuotedCombo combo) {

        public QuotedItem {
            modifiers = modifiers == null ? List.of() : modifiers;
        }
    }

    /** Комбо, в которое входит блюдо (AT-14a): позиции одного комбо идут подряд с одним index. */
    public record QuotedCombo(Long comboId, LocalizedText name) {
    }

    public record QuotedModifier(LocalizedText groupName, LocalizedText optionName, BigDecimal priceDelta) {
    }

    public record QuotedVenue(Long venueId, LocalizedText name, boolean openAt) {
    }

    public record QuotedTable(Long tableId, String number, Long hallId, int floor) {
    }
}
