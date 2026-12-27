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
 * Заказ по секретной ссылке (схема {@code PublicOrder} в order.yaml) — для страницы {@code /o/{token}}. Ссылку
 * пересылают, поэтому персональных данных нет: телефон маскируется, имени и адреса доставки нет (решения
 * 2026-12-22 и 2026-12-23). Полный заказ для персонала — отдельный DTO кассы (AT-07).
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

    public record VenueOrderResponse(Long id, Long venueId, LocalizedText venueName, VenueOrderStatus status,
            Integer etaMinutes, OffsetDateTime acceptedAt, OffsetDateTime readyAt, OffsetDateTime handedAt,
            BigDecimal subtotal, String cancelReason, List<OrderItemResponse> items, int course, boolean rush) {

        static VenueOrderResponse from(VenueOrder venueOrder, Lang lang) {
            return new VenueOrderResponse(venueOrder.getId(), venueOrder.getVenueId(),
                    new LocalizedText(venueOrder.getVenueNameKg(), venueOrder.getVenueNameRu()),
                    venueOrder.getStatus(), venueOrder.getEtaMinutes(), venueOrder.getAcceptedAt(),
                    venueOrder.getReadyAt(), venueOrder.getHandedAt(), venueOrder.getSubtotal(),
                    venueOrder.getCancelReason(),
                    venueOrder.getItems().stream().map(item -> OrderItemResponse.from(item, lang)).toList(),
                    venueOrder.getCourse(), venueOrder.isRush());
        }
    }

    /** Ход доставки без адреса; курьер появится с кассой (AT-07), пока всегда null. */
    public record DeliveryInfo(CourierInfo courier, OffsetDateTime sentAt, OffsetDateTime deliveredAt) {

        static DeliveryInfo from(Delivery d) {
            return d == null ? null : new DeliveryInfo(CourierInfo.from(d), d.getSentAt(), d.getDeliveredAt());
        }
    }

    /**
     * {@code number} — уже отформатированный номер ({@code F-0142}), формат зависит от настроек;
     * {@code paymentId} — текущий (последний) платёж заказа или null.
     */
    public static OrderResponse from(Order order, String number, Long paymentId) {
        return new OrderResponse(order.getId(), number, order.getPublicToken(), order.getType(), order.getStatus(),
                order.getPaymentMethod(), order.getPaymentStatus(), paymentId, maskPhone(order.getPhone()), order.getTableNumber(), order.isServeToTable(), order.getScheduledAt(),
                order.getReservationId(), order.getSubtotal(), order.getDiscount(), order.getPointsUsed(),
                order.getDeliveryFee(), order.getTotal(), order.getPromoCode(), order.getComment(), order.getLang(),
                order.getCreatedAt(), cancelReason(order), DeliveryInfo.from(order.getDelivery()),
                order.getVenueOrders().stream().map(v -> VenueOrderResponse.from(v, order.getLang())).toList());
    }

    /**
     * Причина отмены всего заказа — только текст, без того, кто отменил (это в журнале статусов, гостю не видно).
     * Хранится у подзаказов ({@code venue_order.cancel_reason}); у отменённого заказа — последняя заданная
     * (подзаказы по id). Гость отменяет без причины — null.
     */
    static String cancelReason(Order order) {
        if (order.getCancelReason() != null) {
            return order.getCancelReason();
        }
        if (order.getStatus() != OrderStatus.CANCELLED) {
            return null;
        }
        return order.getVenueOrders().stream().map(VenueOrder::getCancelReason).filter(r -> r != null)
                .reduce((first, last) -> last).orElse(null);
    }

    /** {@code +996555123442} → {@code +996 *** ** 42}. */
    static String maskPhone(String phone) {
        if (phone == null) {
            return null;
        }
        return "+996 *** ** " + phone.substring(phone.length() - 2);
    }
}
