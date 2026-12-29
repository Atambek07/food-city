package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.TABLE_TOKEN;
import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.order.dto.CartItem;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.DeliveryAddress;
import kg.foodcity.order.order.dto.OrderResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Каждый переход ТЗ §10 на настоящей БД: разрешённые, запрещённые (409), журнал, статус заказа, @Version. */
class OrderStatusServiceTest extends OrderApiTestBase {

    private static final String COOK = "15";

    private static final java.util.concurrent.atomic.AtomicInteger PHONES =
            new java.util.concurrent.atomic.AtomicInteger();

    @Autowired
    OrderService orderService;

    @Autowired
    OrderStatusService statusService;

    @Autowired
    OrderRepository orderRepository;

    @Autowired
    EntityManager entityManager;

    @Autowired
    VenueOrderRepository venueOrderRepository;

    @Autowired
    PlatformTransactionManager txManager;

    @BeforeEach
    void coreAnswersTwoVenues() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), table(1)));
    }

    @Test
    void fullKitchenPathCompletesOrder() {
        OrderResponse order = create(OrderType.DINE_IN, PaymentMethod.CASH);
        long kese = venueOrderId(order, 0);
        long pizza = venueOrderId(order, 1);

        VenueOrder accepted = statusService.accept(kese, 12, COOK);
        assertThat(accepted.getStatus()).isEqualTo(VenueOrderStatus.COOKING);
        assertThat(accepted.getEtaMinutes()).isEqualTo(12);
        assertThat(accepted.getAcceptedAt()).isNotNull();
        assertThat(statusService.markReady(kese, COOK).getReadyAt()).isNotNull();
        assertThat(statusService.handOver(kese, "7").getHandedAt()).isNotNull();
        assertThat(orderStatus(order)).isEqualTo(OrderStatus.ACTIVE);

        statusService.accept(pizza, 15, COOK);
        statusService.markReady(pizza, COOK);
        statusService.handOver(pizza, "7");
        assertThat(orderStatus(order)).as("подано, но счёт не оплачен").isEqualTo(OrderStatus.ACTIVE);

        statusService.markPaid(order.id(), "7");

        assertThat(orderStatus(order)).isEqualTo(OrderStatus.COMPLETED);
        assertThat(jdbc.queryForList("SELECT coalesce(from_status, '-') || '>' || to_status || '@' || changed_by"
                + " FROM status_history WHERE venue_order_id = ? ORDER BY id", String.class, kese))
                .containsExactly("->NEW@GUEST", "NEW>COOKING@15", "COOKING>READY@15", "READY>HANDED_OVER@7");
        assertThat(jdbc.queryForList("SELECT to_status FROM status_history WHERE venue_order_id IS NULL ORDER BY id",
                String.class)).containsExactly("ACTIVE", "COMPLETED");
    }

    @Test
    void forbiddenTransitionsAre409() {
        OrderResponse order = create(OrderType.DINE_IN, PaymentMethod.CASH);
        long id = venueOrderId(order, 0);

        assertThatThrownBy(() -> statusService.markReady(id, COOK)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> statusService.handOver(id, COOK)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> statusService.release(id, COOK)).isInstanceOf(ConflictException.class);
        statusService.accept(id, 10, COOK);
        assertThatThrownBy(() -> statusService.accept(id, 10, COOK)).isInstanceOf(ConflictException.class);
        statusService.markReady(id, COOK);
        statusService.handOver(id, COOK);
        assertThatThrownBy(() -> statusService.cancel(id, "поздно", COOK)).isInstanceOf(ConflictException.class);
    }

    @Test
    void etaMustBePositive() {
        long id = venueOrderId(create(OrderType.DINE_IN, PaymentMethod.CASH), 0);

        assertThatThrownBy(() -> statusService.accept(id, 0, COOK)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void payingOnlineOrderSendsItToKitchen() {
        OrderResponse order = create(OrderType.DINE_IN, PaymentMethod.ONLINE);

        Order paid = statusService.markPaid(order.id(), OrderStatusService.SYSTEM);

        assertThat(paid.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(paid.getStatus()).isEqualTo(OrderStatus.ACTIVE);
        assertThat(paid.getVenueOrders()).extracting(VenueOrder::getStatus).containsOnly(VenueOrderStatus.NEW);
        assertThatThrownBy(() -> statusService.markPaid(order.id(), OrderStatusService.SYSTEM))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void paidPreorderWaitsThenIsReleasedToKitchen() {
        OrderResponse order = create(OrderType.PREORDER, PaymentMethod.ONLINE);

        statusService.markPaid(order.id(), OrderStatusService.SYSTEM);
        assertThat(venueOrderStatus(venueOrderId(order, 0))).isEqualTo(VenueOrderStatus.SCHEDULED);

        assertThat(statusService.release(venueOrderId(order, 0), OrderStatusService.SYSTEM).getStatus())
                .isEqualTo(VenueOrderStatus.NEW);
    }

    @Test
    void unpaidOnlineOrderIsCancelledBySystem() {
        OrderResponse order = create(OrderType.DINE_IN, PaymentMethod.ONLINE);

        statusService.cancel(venueOrderId(order, 0), "Не оплачен вовремя", OrderStatusService.SYSTEM);
        statusService.cancel(venueOrderId(order, 1), "Не оплачен вовремя", OrderStatusService.SYSTEM);

        assertThat(orderStatus(order)).isEqualTo(OrderStatus.CANCELLED);
        assertThatThrownBy(() -> statusService.markPaid(order.id(), OrderStatusService.SYSTEM))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void cookCancelsOneVenueOrderWithReasonAndRestCompletes() {
        OrderResponse order = create(OrderType.DINE_IN, PaymentMethod.CASH);
        long kese = venueOrderId(order, 0);
        long pizza = venueOrderId(order, 1);
        statusService.accept(pizza, 10, COOK);

        VenueOrder cancelled = statusService.cancel(pizza, "Закончилось тесто", COOK);
        assertThat(cancelled.getCancelReason()).isEqualTo("Закончилось тесто");
        statusService.accept(kese, 10, COOK);
        statusService.markReady(kese, COOK);
        statusService.handOver(kese, COOK);
        statusService.markPaid(order.id(), "7");

        assertThat(orderStatus(order)).isEqualTo(OrderStatus.COMPLETED);
    }

    @Test
    void deliveryIsReadyWhenAllVenuesReadyAndOutWhenHandedToCourier() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), null));
        OrderResponse order = create(OrderType.DELIVERY, PaymentMethod.CASH);
        for (int i = 0; i < 2; i++) {
            statusService.accept(venueOrderId(order, i), 10, COOK);
            statusService.markReady(venueOrderId(order, i), COOK);
        }
        assertThat(orderStatus(order)).isEqualTo(OrderStatus.READY_FOR_DELIVERY);

        // доставку за наличные можно отдать курьеру без оплаты (решение AT-00 №13)
        statusService.handOver(venueOrderId(order, 0), "3");
        statusService.handOver(venueOrderId(order, 1), "3");

        assertThat(orderStatus(order)).isEqualTo(OrderStatus.OUT_FOR_DELIVERY);
    }

    @Test
    void unpaidPickupCannotBeHandedOver() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), null));
        OrderResponse order = create(OrderType.PICKUP, PaymentMethod.CASH);
        long id = venueOrderId(order, 0);
        statusService.accept(id, 10, COOK);
        statusService.markReady(id, COOK);

        assertThatThrownBy(() -> statusService.handOver(id, "2")).isInstanceOf(ConflictException.class);

        statusService.markPaid(order.id(), "2");
        assertThat(statusService.handOver(id, "2").getStatus()).isEqualTo(VenueOrderStatus.HANDED_OVER);
        assertThat(orderStatus(order)).isEqualTo(OrderStatus.COMPLETED);
    }

    @Test
    void staleCopyOfVenueOrderIsRejectedByVersion() {
        long id = venueOrderId(create(OrderType.DINE_IN, PaymentMethod.CASH), 0);
        TransactionTemplate tx = new TransactionTemplate(txManager);
        VenueOrder stale = tx.execute(s -> entityManager.find(VenueOrder.class, id));

        statusService.accept(id, 10, COOK);

        stale.setEtaMinutes(99);
        // через репозиторий, как в сервисах: исключение переводится в Spring-овое, а его GlobalExceptionHandler → 409
        assertThatThrownBy(() -> venueOrderRepository.save(stale))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    private OrderResponse create(OrderType type, PaymentMethod payment) {
        CreateOrderRequest request = new CreateOrderRequest(type,
                type == OrderType.DINE_IN ? TABLE_TOKEN : null, true,
                type == OrderType.PREORDER ? OffsetDateTime.now().plusHours(2) : null,
                type == OrderType.DELIVERY ? new DeliveryAddress("Чуй 100", null, null, null, null, null) : null,
                List.of(new CartItem(101L, 2, List.of(), null), new CartItem(201L, 1, List.of(), null)),
                "Айгуль", "+996555300" + String.format("%03d", PHONES.incrementAndGet()), payment, null, null, true);
        return orderService.create(request, UUID.randomUUID().toString(), Lang.ru, type == OrderType.PICKUP || type == OrderType.PREORDER ? cashierJwt() : null).order();
    }

    private static long venueOrderId(OrderResponse order, int index) {
        return order.venueOrders().get(index).id();
    }

    private OrderStatus orderStatus(OrderResponse order) {
        return orderRepository.findById(order.id()).orElseThrow().getStatus();
    }

    private VenueOrderStatus venueOrderStatus(long id) {
        return VenueOrderStatus.valueOf(
                jdbc.queryForObject("SELECT status FROM venue_order WHERE id = ?", String.class, id));
    }
}
