package kg.foodcity.order.delivery;

import kg.foodcity.order.courier.CourierService;
import kg.foodcity.order.courier.dto.CourierResponse;
import org.springframework.stereotype.Component;

/** Справочник курьеров BK-09 для доставки (AT-08): нет курьера → 404, выключен → 409 — правила {@link CourierService}. */
@Component
class CourierServiceDirectory implements CourierDirectory {

    private final CourierService couriers;

    CourierServiceDirectory(CourierService couriers) {
        this.couriers = couriers;
    }

    @Override
    public Courier activeCourier(Long courierId) {
        CourierResponse courier = couriers.getActiveCourier(courierId);
        return new Courier(courier.id(), courier.name(), courier.phone());
    }
}
