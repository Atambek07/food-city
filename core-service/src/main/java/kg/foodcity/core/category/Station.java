package kg.foodcity.core.category;

/**
 * Цех кухни, куда уходят блюда категории (ТЗ §6.2). KESE — HOT, COLD, GRILL, BAKERY (список временный),
 * Tez Tez — PIZZA, KITCHEN. У категорий напитков цеха нет (null): бар выбирается по залу стола.
 * Значения совпадают с CHECK {@code category_station_ck} в V5; неизвестное значение в JSON → 400.
 */
public enum Station {
    HOT, COLD, GRILL, BAKERY, PIZZA, KITCHEN
}
