package kg.foodcity.order.order;

import java.util.List;

/**
 * Статус заказа: не задаётся руками, а вычисляется из статусов подзаказов (ТЗ §10, решение AT-00 №9).
 * Исключение — доставка: «В пути» и «Доставлено» ставит кассир (AT-07), их вычисление не откатывает.
 */
public enum OrderStatus {
    AWAITING_PAYMENT, ACTIVE, READY_FOR_DELIVERY, OUT_FOR_DELIVERY, COMPLETED, CANCELLED;

    /**
     * Правила ТЗ §10: все подзаказы отменены → CANCELLED; хоть один ждёт оплаты → AWAITING_PAYMENT;
     * обычный заказ: все живые подзаказы выданы и заказ оплачен → COMPLETED (за столом платят после подачи —
     * до оплаты заказ остаётся активным в счёте официанта); доставка: все готовы → READY_FOR_DELIVERY,
     * все переданы курьеру → OUT_FOR_DELIVERY. Отменённые подзаказы не мешают завершить остальные (частичная отмена).
     */
    public static OrderStatus derive(OrderType type, OrderStatus current, boolean paid,
            List<VenueOrderStatus> parts) {
        if (current == COMPLETED) {
            return COMPLETED;
        }
        List<VenueOrderStatus> alive = parts.stream().filter(s -> s != VenueOrderStatus.CANCELLED).toList();
        if (alive.isEmpty()) {
            return CANCELLED;
        }
        if (alive.contains(VenueOrderStatus.AWAITING_PAYMENT)) {
            return AWAITING_PAYMENT;
        }
        boolean allHanded = alive.stream().allMatch(s -> s == VenueOrderStatus.HANDED_OVER);
        if (type != OrderType.DELIVERY) {
            return allHanded && paid ? COMPLETED : ACTIVE;
        }
        if (allHanded) {
            return OUT_FOR_DELIVERY;
        }
        boolean allReady = alive.stream()
                .allMatch(s -> s == VenueOrderStatus.READY || s == VenueOrderStatus.HANDED_OVER);
        return allReady ? READY_FOR_DELIVERY : ACTIVE;
    }
}
