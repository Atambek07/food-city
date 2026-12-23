package kg.foodcity.order.order.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.Delivery;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderStatus;
import kg.foodcity.order.order.OrderType;
import kg.foodcity.order.order.PaymentMethod;
import kg.foodcity.order.order.PaymentStatus;
import kg.foodcity.order.order.VenueOrder;
import kg.foodcity.order.order.VenueOrderStatus;

/**
 * Заказ с подзаказами (схема {@code Order} в order.yaml) — для страницы {@code /o/{token}}. Телефон гостя
 * маскируется: ссылку пересылают, номер не должен утечь (решение 2026-12-22).
 */
public record OrderResponse(
        Long id,
        String number,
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
        DeliveryInfo delivery,
        List<VenueOrderResponse> venueOrders) {

    public record VenueOrderResponse(Long id, Long venueId, LocalizedText venueName, VenueOrderStatus status,
            Integer etaMinutes, OffsetDateTime acceptedAt, OffsetDateTime readyAt, OffsetDateTime handedAt,
            BigDecimal subtotal, List<OrderItemResponse> items) {

        static VenueOrderResponse from(VenueOrder venueOrder, Lang lang) {
            return new VenueOrderResponse(venueOrder.getId(), venueOrder.getVenueId(),
                    new LocalizedText(venueOrder.getVenueNameKg(), venueOrder.getVenueNameRu()),
                    venueOrder.getStatus(), venueOrder.getEtaMinutes(), venueOrder.getAcceptedAt(),
                    venueOrder.getReadyAt(), venueOrder.getHandedAt(), venueOrder.getSubtotal(),
                    venueOrder.getItems().stream().map(item -> OrderItemResponse.from(item, lang)).toList());
        }
    }

    /** Адрес и ход доставки; курьер появится с кассой (AT-07), пока всегда null. */
    public record DeliveryInfo(String address, String landmark, String entrance, String floor, String apartment,
            String comment, Object courier, OffsetDateTime sentAt, OffsetDateTime deliveredAt) {

        static DeliveryInfo from(Delivery d) {
            return d == null ? null : new DeliveryInfo(d.getAddress(), d.getLandmark(), d.getEntrance(),
                    d.getFloor(), d.getApartment(), d.getComment(), null, d.getSentAt(), d.getDeliveredAt());
        }
    }

    /** {@code number} — уже отформатированный номер ({@code F-0142}), формат зависит от настроек. */
    public static OrderResponse from(Order order, String number) {
        return new OrderResponse(order.getId(), number, order.getPublicToken(), order.getType(), order.getStatus(),
                order.getPaymentMethod(), order.getPaymentStatus(), null, order.getCustomerName(),
                maskPhone(order.getPhone()), order.getTableNumber(), order.isServeToTable(), order.getScheduledAt(),
                order.getReservationId(), order.getSubtotal(), order.getDiscount(), order.getPointsUsed(),
                order.getDeliveryFee(), order.getTotal(), order.getPromoCode(), order.getComment(), order.getLang(),
                order.getCreatedAt(), DeliveryInfo.from(order.getDelivery()),
                order.getVenueOrders().stream().map(v -> VenueOrderResponse.from(v, order.getLang())).toList());
    }

    /** {@code +996555123442} → {@code +996 *** ** 42}. */
    static String maskPhone(String phone) {
        return "+996 *** ** " + phone.substring(phone.length() - 2);
    }
}
