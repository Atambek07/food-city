package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import kg.foodcity.order.order.dto.CartItem;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.OrderResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Выпуск предзаказа на кухню (ТЗ С3, §10 {@code SCHEDULED → NEW}): каждый подзаказ — в «время − время готовки»
 * своей точки (решение AT-00 №26). Плов готовится 10 мин, пицца 15 (CoreFixtures).
 */
class PreorderReleaseSchedulerTest extends OrderApiTestBase {

    private static final AtomicInteger PHONES = new AtomicInteger();

    @Autowired
    OrderService orderService;

    @Autowired
    OrderStatusService statusService;

    @Autowired
    PreorderReleaseScheduler scheduler;

    @Autowired
    OrderRepository orderRepository;

    @Autowired
    VenueOrderRepository venueOrderRepository;

    @BeforeEach
    void coreAnswersTwoVenues() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), null));
    }

    @Test
    void eachVenueIsReleasedAtItsOwnMinute() {
        OrderResponse order = preorder(PaymentMethod.CASH);
        OffsetDateTime at = scheduledAt(order);
        long kese = order.venueOrders().get(0).id();
        long pizza = order.venueOrders().get(1).id();
        assertThat(status(kese)).isEqualTo(VenueOrderStatus.SCHEDULED);

        scheduler.releaseDue(at.minusMinutes(15).minusSeconds(1));
        assertThat(status(pizza)).as("за 15 мин 1 с — ещё рано").isEqualTo(VenueOrderStatus.SCHEDULED);

        scheduler.releaseDue(at.minusMinutes(15));
        assertThat(status(pizza)).as("пицца — ровно за 15 мин").isEqualTo(VenueOrderStatus.NEW);
        assertThat(status(kese)).as("плову ещё рано").isEqualTo(VenueOrderStatus.SCHEDULED);

        scheduler.releaseDue(at.minusMinutes(10));
        assertThat(status(kese)).as("плов — за 10 мин").isEqualTo(VenueOrderStatus.NEW);

        // повторный запуск ничего не ломает: уже выпущенные не трогаются
        scheduler.releaseDue(at.minusMinutes(10));
        assertThat(status(kese)).isEqualTo(VenueOrderStatus.NEW);
        assertThat(orderRepository.findById(order.id()).orElseThrow().getStatus()).isEqualTo(OrderStatus.ACTIVE);
    }

    @Test
    void cancelledAndUnpaidOnlinePreordersStayOffTheKitchen() {
        OrderResponse cancelled = preorder(PaymentMethod.CASH);
        statusService.cancelByGuest(cancelled.id());
        OrderResponse unpaidOnline = preorder(PaymentMethod.ONLINE);

        scheduler.releaseDue(scheduledAt(cancelled).plusMinutes(1));

        assertThat(cancelled.venueOrders()).allSatisfy(v -> assertThat(status(v.id())).isEqualTo(VenueOrderStatus.CANCELLED));
        assertThat(unpaidOnline.venueOrders())
                .as("онлайн-предзаказ без оплаты ждёт оплаты, на кухню не уходит")
                .allSatisfy(v -> assertThat(status(v.id())).isEqualTo(VenueOrderStatus.AWAITING_PAYMENT));
    }

    @Test
    void paidOnlinePreorderIsReleasedToo() {
        OrderResponse order = preorder(PaymentMethod.ONLINE);
        statusService.markPaid(order.id(), OrderStatusService.SYSTEM);

        scheduler.releaseDue(scheduledAt(order).minusMinutes(10));

        assertThat(order.venueOrders()).allSatisfy(v -> assertThat(status(v.id())).isEqualTo(VenueOrderStatus.NEW));
    }

    private OrderResponse preorder(PaymentMethod payment) {
        CreateOrderRequest request = new CreateOrderRequest(OrderType.PREORDER, null, true,
                OffsetDateTime.now().plusHours(3), null,
                List.of(new CartItem(101L, 1, List.of(), null), new CartItem(201L, 1, List.of(), null)),
                null, null, "Айгуль", "+996555400" + String.format("%03d", PHONES.incrementAndGet()), payment,
                null, null, true);
        return orderService.create(request, UUID.randomUUID().toString(), Lang.ru, null).order();
    }

    /** Время из БД, а не из запроса: timestamptz хранит микросекунды, Java — наносекунды. */
    private OffsetDateTime scheduledAt(OrderResponse order) {
        return orderRepository.findById(order.id()).orElseThrow().getScheduledAt();
    }

    private VenueOrderStatus status(long venueOrderId) {
        return venueOrderRepository.findById(venueOrderId).orElseThrow().getStatus();
    }
}
