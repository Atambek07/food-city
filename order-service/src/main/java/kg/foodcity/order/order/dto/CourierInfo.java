package kg.foodcity.order.order.dto;

import kg.foodcity.order.order.Delivery;

/**
 * Курьер доставки (order.yaml {@code Courier}) — снимок при назначении (AT-08). Гость видит имя и телефон после
 * «В пути» (ТЗ С4); {@code active} — всегда true: назначают только активного.
 */
public record CourierInfo(Long id, String name, String phone, boolean active) {

    public static CourierInfo from(Delivery d) {
        return d == null || d.getCourierId() == null ? null
                : new CourierInfo(d.getCourierId(), d.getCourierName(), d.getCourierPhone(), true);
    }
}
