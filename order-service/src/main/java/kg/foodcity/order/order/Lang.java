package kg.foodcity.order.order;

/** Язык заказа: на нём гость получает уведомления и видит названия модификаторов (ТЗ §3). */
public enum Lang {
    kg, ru;

    /** Значение заголовка Accept-Language → язык; всё, кроме кыргызского, — русский (common.yaml). */
    public static Lang fromHeader(String acceptLanguage) {
        if (acceptLanguage == null) {
            return ru;
        }
        String value = acceptLanguage.trim().toLowerCase();
        return value.startsWith("kg") || value.startsWith("ky") ? kg : ru;
    }
}
