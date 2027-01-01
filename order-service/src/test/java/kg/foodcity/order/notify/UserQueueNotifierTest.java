package kg.foodcity.order.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import kg.foodcity.order.common.ws.UserWsEvent;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderNumberService;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.StatusChangedEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

/** Личное уведомление уходит только владельцу-клиенту; заказ гостя без входа — мимо очереди. */
class UserQueueNotifierTest {

    private final OrderRepository orders = mock(OrderRepository.class);
    private final OrderNumberService numbers = mock(OrderNumberService.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final UserQueueNotifier notifier = new UserQueueNotifier(orders, numbers, events);

    @Test
    void customerOrderGoesToOwnersQueue() {
        Order order = order(42L);
        when(numbers.format(7)).thenReturn("A-007");

        notifier.onStatusChanged(new StatusChangedEvent(1L, 5L, "READY"));

        ArgumentCaptor<UserWsEvent> sent = ArgumentCaptor.forClass(UserWsEvent.class);
        verify(events).publishEvent(sent.capture());
        assertThat(sent.getValue().user()).isEqualTo("42");
        assertThat(sent.getValue().payload()).isEqualTo(
                new UserQueueNotifier.OrderStatusNotification(order.getPublicToken(), "A-007", "READY"));
    }

    @Test
    void guestOrderIsNotSent() {
        order(null);

        notifier.onStatusChanged(new StatusChangedEvent(1L, null, "CANCELLED"));

        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void missingOrderIsOnlyLogged() {
        when(orders.findById(1L)).thenReturn(Optional.empty());

        notifier.onStatusChanged(new StatusChangedEvent(1L, null, "CANCELLED"));

        verify(events, never()).publishEvent(any(Object.class));
    }

    private Order order(Long customerId) {
        Order order = mock(Order.class);
        when(order.getCustomerId()).thenReturn(customerId);
        when(order.getPublicToken()).thenReturn("tok");
        when(order.getNumber()).thenReturn(7);
        when(orders.findById(1L)).thenReturn(Optional.of(order));
        return order;
    }
}
