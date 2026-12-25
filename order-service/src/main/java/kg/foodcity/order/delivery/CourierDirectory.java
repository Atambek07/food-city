package kg.foodcity.order.delivery;

/**
 * Справочник курьеров для назначения на доставку (AT-08). Сам справочник — BK-09 (таблица {@code courier}, CRUD админа);
 * здесь только то, что нужно доставке: активный курьер по id.
 */
public interface CourierDirectory {

    /** Курьер для назначения: нет такого → 404, выключен → 409 (исключения API). */
    Courier activeCourier(Long courierId);

    record Courier(Long id, String name, String phone) {
    }
}
