package kg.foodcity.order.waiter;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.common.security.OwnershipGuard;
import kg.foodcity.order.kitchen.dto.KitchenTicket;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderNumberService;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.OrderStatusService;
import kg.foodcity.order.order.VenueOrder;
import kg.foodcity.order.order.VenueOrderRepository;
import kg.foodcity.order.order.VenueOrderStatus;
import kg.foodcity.order.order.dto.StaffOrderResponse;
import kg.foodcity.order.payment.Payment;
import kg.foodcity.order.payment.PaymentRepository;
import kg.foodcity.order.payment.PaymentService;
import kg.foodcity.order.waiter.dto.Bill;
import kg.foodcity.order.waiter.dto.Bill.VenueAmount;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Телефон официанта (ТЗ §4 WAITER, §3 «Подача» и «Оплата в зале», С6а): готовые к подаче подзаказы своего зала,
 * «Подано», счёт стола по точкам, «Оплачено». Зал — claim {@code hallId} в JWT ({@link OwnershipGuard}); чужой зал
 * → 403. Владение проверяется скалярным запросом до перехода: заказ впервые грузится под блокировкой в
 * {@link OrderStatusService} / {@link PaymentService}.
 */
@Service
@Transactional
public class WaiterService {

    private final VenueOrderRepository venueOrders;
    private final OrderRepository orders;
    private final OrderStatusService statusService;
    private final PaymentService paymentService;
    private final PaymentRepository payments;
    private final OrderNumberService numbers;
    private final OwnershipGuard ownershipGuard;
    private final Clock clock;
    private final kg.foodcity.order.cashier.CashShiftService cashShifts;

    public WaiterService(VenueOrderRepository venueOrders, OrderRepository orders, OrderStatusService statusService,
            PaymentService paymentService, PaymentRepository payments, OrderNumberService numbers,
            OwnershipGuard ownershipGuard, Clock clock, kg.foodcity.order.cashier.CashShiftService cashShifts) {
        this.cashShifts = cashShifts;
        this.venueOrders = venueOrders;
        this.orders = orders;
        this.statusService = statusService;
        this.paymentService = paymentService;
        this.payments = payments;
        this.numbers = numbers;
        this.ownershipGuard = ownershipGuard;
        this.clock = clock;
    }

    /** Готовые подзаказы зала «принести к столу». {@code hall} не указан — зал из токена; чужой — 403. */
    @Transactional(readOnly = true)
    public List<KitchenTicket> ready(Long hall) {
        Long hallId = hall != null ? hall : ownershipGuard.currentHallId();
        ownershipGuard.checkHall(hallId);
        return venueOrders.findReadyToServe(hallId).stream()
                .map(v -> KitchenTicket.from(v, numbers.format(v.getOrder().getNumber())))
                .toList();
    }

    /** «Подано»: {@code READY → HANDED_OVER}. За столом гость платит после подачи (AT-04a). */
    public KitchenTicket served(Long venueOrderId, String waiter) {
        ownershipGuard.checkHall(venueOrders.findHallIdById(venueOrderId)
                .orElseThrow(() -> new NotFoundException("Подзаказ не найден")));
        VenueOrder venueOrder = statusService.handOver(venueOrderId, waiter);
        return KitchenTicket.from(venueOrder, numbers.format(venueOrder.getOrder().getNumber()));
    }

    /**
     * Счёт стола за текущий рабочий день: неоплаченные живые заказы, разбивка по точкам. Номер стола глобально
     * уникален ({@code 1-07}, решение AT-03 №12); стол чужого зала — 403. Нет неоплаченных — пустой счёт.
     */
    @Transactional(readOnly = true)
    public Bill bill(String tableNumber) {
        ownershipGuard.currentHallId(); // официант без зала в токене — 403, даже если у стола нет заказов
        List<Order> unpaid = orders.findUnpaidByTable(tableNumber, numbers.businessDate(OffsetDateTime.now(clock)));
        unpaid.forEach(o -> ownershipGuard.checkHall(o.getHallId()));
        Map<Long, VenueAmount> byVenue = new LinkedHashMap<>();
        for (Order order : unpaid) {
            for (VenueOrder v : order.getVenueOrders()) {
                if (v.getStatus() == VenueOrderStatus.CANCELLED) {
                    continue;
                }
                byVenue.merge(v.getVenueId(),
                        new VenueAmount(v.getVenueId(), new LocalizedText(v.getVenueNameKg(), v.getVenueNameRu()),
                                v.getSubtotal()),
                        (a, b) -> new VenueAmount(a.venueId(), a.venueName(), a.amount().add(b.amount())));
            }
        }
        BigDecimal total = unpaid.stream().map(Order::amountDue).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        return new Bill(tableNumber, unpaid.stream().map(this::toResponse).toList(), List.copyOf(byVenue.values()),
                total);
    }

    /** «Оплачено: наличные / карта / QR-терминал» — заказ своего зала. */
    public StaffOrderResponse markPaid(Long orderId, Payment.Method method, Long cashShiftId, String waiter) {
        ownershipGuard.checkHall(orders.findHallIdById(orderId)
                .orElseThrow(() -> new NotFoundException("Заказ не найден")));
        Long shift = method == Payment.Method.CASH ? cashShifts.forStaff(cashShiftId) : null;
        return toResponse(paymentService.markPaidOnSite(orderId, method, waiter, shift));
    }

    private StaffOrderResponse toResponse(Order order) {
        return StaffOrderResponse.from(order, numbers.format(order.getNumber()),
                payments.findLastIdByOrderId(order.getId()));
    }
}
