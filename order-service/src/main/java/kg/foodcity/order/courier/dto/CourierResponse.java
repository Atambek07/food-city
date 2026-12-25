package kg.foodcity.order.courier.dto;

import kg.foodcity.order.courier.Courier;

/** Схема {@code Courier} в order.yaml: наружу отдаём DTO, а не entity. */
public record CourierResponse(Long id, String name, String phone, boolean active) {

    public static CourierResponse from(Courier courier) {
        return new CourierResponse(courier.getId(), courier.getName(), courier.getPhone(), courier.isActive());
    }
}
