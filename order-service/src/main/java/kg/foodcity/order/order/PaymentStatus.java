package kg.foodcity.order.order;

/** Статус оплаты заказа ({@code orders.payment_status}, ТЗ §9). */
public enum PaymentStatus {
    UNPAID, PENDING, PAID, REFUNDED
}
