package kg.foodcity.order.courier;

import java.util.List;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.courier.dto.CourierRequest;
import kg.foodcity.order.courier.dto.CourierResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Справочник курьеров (ТЗ §6.5): CRUD админа, список для кассы и {@link #getActiveCourier(Long)} для назначения
 * курьера на доставку (AT-08).
 */
@Service
public class CourierService {

    private final CourierRepository couriers;

    public CourierService(CourierRepository couriers) {
        this.couriers = couriers;
    }

    /** {@code active = null} — все курьеры; true — только включённые, false — только выключенные. */
    @Transactional(readOnly = true)
    public List<CourierResponse> list(Boolean active) {
        List<Courier> found = active == null
                ? couriers.findAllByOrderByNameAscIdAsc()
                : couriers.findAllByActiveOrderByNameAscIdAsc(active);
        return found.stream().map(CourierResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public CourierResponse get(Long id) {
        return CourierResponse.from(find(id));
    }

    @Transactional
    public CourierResponse create(CourierRequest request) {
        Courier courier = new Courier();
        fill(courier, request);
        return CourierResponse.from(couriers.save(courier));
    }

    @Transactional
    public CourierResponse update(Long id, CourierRequest request) {
        Courier courier = find(id);
        fill(courier, request);
        return CourierResponse.from(couriers.saveAndFlush(courier));
    }

    /**
     * Курьера, который уже возил доставки, не удаляем: на него ссылаются доставки (FK без каскада), а база на такое
     * удаление ответила бы 500. Вместо этого 409 «выключите его». Строка курьера под блокировкой — параллельное
     * назначение на доставку ждёт конца удаления.
     */
    @Transactional
    public void delete(Long id) {
        Courier courier = couriers.findForUpdateById(id).orElseThrow(CourierService::notFound);
        if (couriers.hasDeliveries(id)) {
            throw new ConflictException("Курьер уже возил доставки — выключите его (active = false)");
        }
        couriers.delete(courier);
    }

    /**
     * Для назначения на доставку (AT-08): курьер есть и включён. Нет курьера — 404, выключен — 409.
     * Вызывающий метод в своей транзакции получает ответ одной строкой.
     */
    @Transactional(readOnly = true)
    public CourierResponse getActiveCourier(Long id) {
        Courier courier = find(id);
        if (!courier.isActive()) {
            throw new ConflictException("Курьер выключен, назначить нельзя");
        }
        return CourierResponse.from(courier);
    }

    /** Имя без пробелов по краям; {@code active} не передан — курьер включён. */
    private static void fill(Courier courier, CourierRequest request) {
        courier.apply(request.name().strip(), request.phone(), !Boolean.FALSE.equals(request.active()));
    }

    private Courier find(Long id) {
        return couriers.findById(id).orElseThrow(CourierService::notFound);
    }

    private static NotFoundException notFound() {
        return new NotFoundException("Курьер не найден");
    }
}
