package kg.foodcity.order.order;

import static kg.foodcity.order.order.VenueOrderStatus.AWAITING_PAYMENT;
import static kg.foodcity.order.order.VenueOrderStatus.CANCELLED;
import static kg.foodcity.order.order.VenueOrderStatus.COOKING;
import static kg.foodcity.order.order.VenueOrderStatus.HANDED_OVER;
import static kg.foodcity.order.order.VenueOrderStatus.NEW;
import static kg.foodcity.order.order.VenueOrderStatus.READY;
import static kg.foodcity.order.order.VenueOrderStatus.SCHEDULED;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Вычисление статуса заказа из подзаказов (ТЗ §10, решение AT-00 №9). */
class OrderStatusTest {

    @Test
    void regularOrderCompletesWhenAllAliveVenueOrdersAreHandedOver() {
        assertThat(derive(OrderType.DINE_IN, NEW, COOKING)).isEqualTo(OrderStatus.ACTIVE);
        assertThat(derive(OrderType.PREORDER, SCHEDULED)).isEqualTo(OrderStatus.ACTIVE);
        assertThat(derive(OrderType.PICKUP, HANDED_OVER, READY)).isEqualTo(OrderStatus.ACTIVE);
        assertThat(derive(OrderType.DINE_IN, HANDED_OVER, HANDED_OVER)).isEqualTo(OrderStatus.COMPLETED);
        // за столом платят после подачи: без оплаты заказ остаётся активным
        assertThat(OrderStatus.derive(OrderType.DINE_IN, OrderStatus.ACTIVE, false, List.of(HANDED_OVER)))
                .isEqualTo(OrderStatus.ACTIVE);
        // частичная отмена: отменённый подзаказ не мешает завершить остальные
        assertThat(derive(OrderType.DINE_IN, HANDED_OVER, CANCELLED)).isEqualTo(OrderStatus.COMPLETED);
    }

    @Test
    void allCancelledIsCancelled() {
        assertThat(derive(OrderType.DINE_IN, CANCELLED, CANCELLED)).isEqualTo(OrderStatus.CANCELLED);
        assertThat(derive(OrderType.DELIVERY, CANCELLED)).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void anyUnpaidVenueOrderMeansAwaitingPayment() {
        assertThat(derive(OrderType.DINE_IN, AWAITING_PAYMENT, AWAITING_PAYMENT))
                .isEqualTo(OrderStatus.AWAITING_PAYMENT);
        assertThat(derive(OrderType.DINE_IN, AWAITING_PAYMENT, CANCELLED)).isEqualTo(OrderStatus.AWAITING_PAYMENT);
    }

    @Test
    void deliveryGoesReadyThenOutForDelivery() {
        assertThat(derive(OrderType.DELIVERY, READY, COOKING)).isEqualTo(OrderStatus.ACTIVE);
        assertThat(derive(OrderType.DELIVERY, READY, READY, CANCELLED)).isEqualTo(OrderStatus.READY_FOR_DELIVERY);
        assertThat(derive(OrderType.DELIVERY, HANDED_OVER, HANDED_OVER)).isEqualTo(OrderStatus.OUT_FOR_DELIVERY);
    }

    @Test
    void deliveredOrderStaysCompleted() {
        assertThat(OrderStatus.derive(OrderType.DELIVERY, OrderStatus.COMPLETED, true, List.of(HANDED_OVER)))
                .isEqualTo(OrderStatus.COMPLETED);
    }

    private static OrderStatus derive(OrderType type, VenueOrderStatus... parts) {
        return OrderStatus.derive(type, OrderStatus.ACTIVE, true, List.of(parts));
    }
}
