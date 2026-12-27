package kg.foodcity.order.order.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.order.order.Delivery;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderSource;
import kg.foodcity.order.order.OrderStatus;
import kg.foodcity.order.order.OrderType;
import kg.foodcity.order.order.PaymentMethod;
import kg.foodcity.order.order.PaymentStatus;
import kg.foodcity.order.order.dto.OrderResponse.VenueOrderResponse;

/**
 * Полный заказ для персонала (схема {@code Order} в order.yaml): касса и официант видят имя, телефон и адрес
 * доставки, чтобы связаться с гостем. Гостю по ссылке уходит {@link OrderResponse} без персональных данных.
 */
public record StaffOrderResponse(
        Long id,
        String number,
        OrderSource source,
        String externalRef,
        String publicToken,
        OrderType type,
        OrderStatus status,
        PaymentMethod paymentMethod,
        PaymentStatus paymentStatus,
        Long paymentId,
        String customerName,
        String phone,
        String tableNumber,
        boolean serveToTable,
        OffsetDateTime scheduledAt,
        Long reservationId,
        BigDecimal subtotal,
        BigDecimal discount,
        BigDecimal pointsUsed,
        BigDecimal deliveryFee,
        BigDecimal total,
        String promoCode,
        String comment,
        Lang lang,
        OffsetDateTime createdAt,
        String cancelReason,
        DeliveryInfo delivery,
        List<VenueOrderResponse> venueOrders) {

    /** Адрес и ход доставки; курьер — снимок при назначении (AT-08), до «В пути» null. */
    public record DeliveryInfo(String address, String landmark, String entrance, String floor, String apartment,
            String comment, CourierInfo courier, OffsetDateTime sentAt, OffsetDateTime deliveredAt) {

        static DeliveryInfo from(Delivery d) {
            return d == null ? null : new DeliveryInfo(d.getAddress(), d.getLandmark(), d.getEntrance(), d.getFloor(),
                    d.getApartment(), d.getComment(), CourierInfo.from(d), d.getSentAt(), d.getDeliveredAt());
        }
    }

    /** {@code number} — отформатированный номер ({@code F-0142}), {@code paymentId} — последний платёж или null. */
    public static StaffOrderResponse from(Order order, String number, Long paymentId) {
        return new StaffOrderResponse(order.getId(), number, order.getSource(), order.getExternalRef(), order.getPublicToken(), order.getType(),
                order.getStatus(), order.getPaymentMethod(), order.getPaymentStatus(), paymentId,
                order.getCustomerName(), order.getPhone(), order.getTableNumber(), order.isServeToTable(),
                order.getScheduledAt(), order.getReservationId(), order.getSubtotal(), order.getDiscount(),
                order.getPointsUsed(), order.getDeliveryFee(), order.getTotal(), order.getPromoCode(),
                order.getComment(), order.getLang(), order.getCreatedAt(), OrderResponse.cancelReason(order),
                DeliveryInfo.from(order.getDelivery()),
                order.getVenueOrders().stream().map(v -> VenueOrderResponse.from(v, order.getLang())).toList());
    }
}
