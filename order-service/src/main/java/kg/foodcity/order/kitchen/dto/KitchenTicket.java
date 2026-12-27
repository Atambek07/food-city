package kg.foodcity.order.kitchen.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.function.Predicate;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderSource;
import kg.foodcity.order.order.OrderItem;
import kg.foodcity.order.order.OrderType;
import kg.foodcity.order.order.PaymentStatus;
import kg.foodcity.order.order.VenueOrder;
import kg.foodcity.order.order.VenueOrderStatus;
import kg.foodcity.order.order.dto.OrderItemResponse;

/**
 * Подзаказ на экране кухни (схема {@code KitchenTicket} в order.yaml): поля {@code VenueOrder} плюс то, что повару
 * нужно видеть крупно — номер, тип, стол, «не оплачено», время предзаказа, комментарий гостя.
 * {@code suggestedEtaMinutes} — подсказка системы (самая долгая готовка позиций), повар подтверждает или меняет (ТЗ §3).
 * Имени и телефона гостя нет: кухне они не нужны.
 */
public record KitchenTicket(
        Long id,
        Long venueId,
        LocalizedText venueName,
        VenueOrderStatus status,
        Integer etaMinutes,
        int suggestedEtaMinutes,
        OffsetDateTime acceptedAt,
        OffsetDateTime readyAt,
        OffsetDateTime handedAt,
        BigDecimal subtotal,
        List<OrderItemResponse> items,
        Long orderId,
        String orderNumber,
        OrderSource source,
        String externalRef,
        OrderType orderType,
        String tableNumber,
        boolean serveToTable,
        OffsetDateTime scheduledAt,
        PaymentStatus paymentStatus,
        String comment,
        OffsetDateTime createdAt,
        // R3: причина последней задержки — кухне и официанту (гостю не отдаётся)
        String etaReason,
        OffsetDateTime delayedAt,
        // R3c: приоритет и курс подзаказа
        boolean rush,
        int course) {

    /** {@code orderNumber} — уже отформатированный номер ({@code F-0142}). */
    public static KitchenTicket from(VenueOrder venueOrder, String orderNumber) {
        return from(venueOrder, orderNumber, item -> true);
    }

    /** Только позиции, прошедшие фильтр (планшет одного цеха, ТЗ §6.2). */
    public static KitchenTicket from(VenueOrder venueOrder, String orderNumber, Predicate<OrderItem> items) {
        Order order = venueOrder.getOrder();
        return new KitchenTicket(venueOrder.getId(), venueOrder.getVenueId(),
                new LocalizedText(venueOrder.getVenueNameKg(), venueOrder.getVenueNameRu()), venueOrder.getStatus(),
                venueOrder.getEtaMinutes(), venueOrder.getPrepMinutes(), venueOrder.getAcceptedAt(),
                venueOrder.getReadyAt(), venueOrder.getHandedAt(), venueOrder.getSubtotal(),
                venueOrder.getItems().stream().filter(items)
                        .map(item -> OrderItemResponse.from(item, order.getLang())).toList(),
                order.getId(), orderNumber, order.getSource(), order.getExternalRef(),
                order.getType(), order.getTableNumber(), order.isServeToTable(),
                order.getScheduledAt(), order.getPaymentStatus(), order.getComment(), order.getCreatedAt(),
                venueOrder.getEtaReason(), venueOrder.getDelayedAt(), venueOrder.isRush(), venueOrder.getCourse());
    }
}
