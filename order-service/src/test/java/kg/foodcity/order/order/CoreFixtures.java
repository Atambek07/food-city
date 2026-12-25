package kg.foodcity.order.order;

import java.math.BigDecimal;
import java.util.List;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.client.InternalQuoteResponse;
import kg.foodcity.order.order.client.InternalQuoteResponse.QuotedItem;
import kg.foodcity.order.order.client.InternalQuoteResponse.QuotedModifier;
import kg.foodcity.order.order.client.InternalQuoteResponse.QuotedTable;
import kg.foodcity.order.order.client.InternalQuoteResponse.QuotedVenue;

/** Ответы core {@code /internal/quote} для тестов: точки и цены как в примере С1 core.yaml (условные). */
public final class CoreFixtures {

    public static final String TABLE_TOKEN = "q7Hn2VdP0xLm4KsR9tYb6WcE1uZa8FgJ";

    private CoreFixtures() {
    }

    public static QuotedItem plov(int index) {
        return item(index, 101, 1, "Ташкент палоосу", "Плов ташкентский", Station.HOT, "350.00", 10);
    }

    public static QuotedItem pizza(int index) {
        return item(index, 201, 2, "Пепперони", "Пепперони", Station.PIZZA, "590.00", 15);
    }

    /** Чай с мёдом: у Напитков цеха нет, бар выбирает order. */
    public static QuotedItem teaWithHoney(int index) {
        return new QuotedItem(index, 301L, 3L, new LocalizedText("Пайдалуу чайы", "Чай «Пайдалуу»"), null,
                new BigDecimal("190.00"), 3,
                List.of(new QuotedModifier(new LocalizedText("Чайга кошумчалар", "Добавки к чаю"),
                        new LocalizedText("Бал", "Мёд"), new BigDecimal("70.00"))), null);
    }

    public static QuotedItem item(int index, long dishId, long venueId, String kg, String ru, Station station,
            String price, int prepMinutes) {
        return new QuotedItem(index, dishId, venueId, new LocalizedText(kg, ru), station, new BigDecimal(price),
                prepMinutes, List.of(), null);
    }

    public static List<QuotedVenue> openVenues() {
        return List.of(venue(1, true), venue(2, true), venue(3, true));
    }

    public static QuotedVenue venue(long id, boolean open) {
        String[][] names = {{"KESE Чайканасы", "KESE Чайкана"}, {"Tez Tez Pizza", "Tez Tez Pizza"},
                {"Суусундуктар", "Напитки"}};
        return new QuotedVenue(id, new LocalizedText(names[(int) id - 1][0], names[(int) id - 1][1]), open);
    }

    public static QuotedTable table(int floor) {
        return new QuotedTable(7L, floor + "-07", (long) floor, floor);
    }

    public static InternalQuoteResponse response(List<QuotedItem> items, QuotedTable table, FieldError... errors) {
        return new InternalQuoteResponse(items, openVenues(), table, List.of(errors));
    }
}
