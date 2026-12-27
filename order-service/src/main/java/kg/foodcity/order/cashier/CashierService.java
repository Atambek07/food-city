package kg.foodcity.order.cashier;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kg.foodcity.order.audit.AuditService;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.delivery.CourierDirectory;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderNumberService;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.OrderService;
import kg.foodcity.order.order.OrderStatus;
import kg.foodcity.order.order.OrderStatusService;
import kg.foodcity.order.order.PaymentMethod;
import kg.foodcity.order.order.PaymentStatus;
import kg.foodcity.order.order.VenueOrder;
import kg.foodcity.order.order.VenueOrderStatus;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.ExternalOrderRequest;
import kg.foodcity.order.order.dto.StaffOrderResponse;
import kg.foodcity.order.payment.Payment;
import kg.foodcity.order.payment.PaymentRepository;
import kg.foodcity.order.payment.PaymentService;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Касса-оператор (ТЗ §4 CASHIER, §6.12, С7): видит все заказы, принимает оплату, отменяет и возвращает деньги,
 * оформляет заказ за гостя. Переходы — только через {@link OrderStatusService} и {@link PaymentService}: заказ
 * впервые грузится в транзакции под блокировкой (javadoc {@code lockOrder}).
 */
@Service
public class CashierService {

    static final String REFUND_REASON = "Возврат на кассе";

    /** {@code F-0142}, {@code f142}, {@code 142}: номер заказа; префикс любой (он задаётся настройкой ⚠). */
    private static final Pattern NUMBER = Pattern.compile("^(?:[A-Za-z]+-?)?(\\d{1,6})$");
    /** Меньше 7 цифр телефоном не считаем: по 3–4 цифрам нашлась бы половина гостей. */
    private static final int MIN_PHONE_DIGITS = 7;
    private static final int PHONE_DIGITS = 9;

    private final OrderRepository orders;
    private final OrderService orderService;
    private final OrderStatusService statusService;
    private final PaymentService paymentService;
    private final PaymentRepository payments;
    private final OrderNumberService numbers;
    private final TransactionTemplate tx;
    private final CourierDirectory couriers;

    private final AuditService audit;
    private final CashShiftService cashShifts;

    public CashierService(OrderRepository orders, OrderService orderService, OrderStatusService statusService,
            PaymentService paymentService, PaymentRepository payments, OrderNumberService numbers,
            PlatformTransactionManager txManager, CourierDirectory couriers, AuditService audit,
            CashShiftService cashShifts) {
        this.audit = audit;
        this.cashShifts = cashShifts;
        this.orders = orders;
        this.orderService = orderService;
        this.statusService = statusService;
        this.paymentService = paymentService;
        this.payments = payments;
        this.numbers = numbers;
        this.tx = new TransactionTemplate(txManager);
        this.couriers = couriers;
    }

    /**
     * Поиск по номеру ({@code F-0142} или {@code 142}) или телефону (последние цифры, от 7). Без запроса — все
     * незавершённые заказы: неоплаченный вчерашний заказ тоже требует внимания кассира.
     */
    @Transactional(readOnly = true)
    public List<StaffOrderResponse> search(String q) {
        String query = q == null ? "" : q.strip();
        List<Order> found;
        Matcher number = NUMBER.matcher(query);
        String digits = query.replaceAll("\\D", "");
        if (query.isEmpty()) {
            found = orders.findTop200ByStatusNotInOrderByCreatedAtDesc(
                    EnumSet.of(OrderStatus.COMPLETED, OrderStatus.CANCELLED));
        } else if (number.matches()) {
            found = orders.findTop20ByNumberOrderByCreatedAtDesc(Integer.parseInt(number.group(1)));
        } else if (digits.length() >= MIN_PHONE_DIGITS) {
            found = orders.findTop20ByPhoneEndingWithOrderByCreatedAtDesc(
                    digits.substring(Math.max(0, digits.length() - PHONE_DIGITS)));
        } else {
            found = List.of();
        }
        Map<Long, Long> paymentIds = new HashMap<>();
        if (!found.isEmpty()) {
            payments.findLastIdsByOrderIds(found.stream().map(Order::getId).toList())
                    .forEach(row -> paymentIds.put((Long) row[0], (Long) row[1]));
        }
        return found.stream()
                .map(o -> StaffOrderResponse.from(o, numbers.format(o.getNumber()), paymentIds.get(o.getId())))
                .toList();
    }

    public StaffOrderResponse createExternal(ExternalOrderRequest request, Lang lang, Jwt cashier) {
        Long id = orderService.createExternal(request, lang, cashier).order().id();
        return tx.execute(status -> toResponse(orders.findById(id).orElseThrow()));
    }

    /**
     * Заказ за гостя (ТЗ §3 «Кассовый заказ»): только оплата на месте, сразу на кухню с меткой «не оплачено».
     * Лимит неоплаченных на телефон ⚠ {@code cashier.unpaid_per_phone} проверяет {@link OrderService} (AT-04a).
     * Idempotency-Key у кассы не требуется (решение AT-03 №23): каждый запрос — новый ключ.
     */
    /** Заказ и признак «создан сейчас» (201) или «повтор Idempotency-Key» (200). */
    public record Created(StaffOrderResponse order, boolean created) {
    }

    /** Idempotency-Key обязателен (ТЗ v1.0 §6.7): повтор после обрыва сети не создаёт второй заказ. */
    public Created create(CreateOrderRequest request, String idempotencyKey, Lang headerLang, Jwt cashier) {
        if (request.paymentMethod() != PaymentMethod.CASH) {
            throw new BadRequestException("Заказ на кассе оплачивается на месте: paymentMethod = CASH");
        }
        OrderService.CreateResult result = orderService.create(request, idempotencyKey, headerLang, cashier);
        Long id = result.order().id();
        return new Created(tx.execute(status -> toResponse(orders.findById(id).orElseThrow())), result.created());
    }

    /** «Оплачено» на кассе: наличные по умолчанию, или карта / QR-терминал. */
    @Transactional
    public StaffOrderResponse markPaid(Long orderId, Payment.Method method, String cashier) {
        Long cashShiftId = method == Payment.Method.CASH ? cashShifts.requireOpen(cashier) : null;
        return toResponse(paymentService.markPaidOnSite(orderId, method, cashier, cashShiftId));
    }

    /**
     * Возврат оплаченного заказа (ТЗ §6.12, решение AT-03 №20): отменяются невыданные подзаказы, деньги
     * возвращает {@link PaymentService} по событию отмены — не больше оплаченного (частично — сумма отменённых
     * подзаказов, целиком — весь остаток платежа).
     */
    @Transactional
    public StaffOrderResponse refund(Long orderId, String reason, String cashier) {
        String why = reason == null ? REFUND_REASON : reason;
        StaffOrderResponse response = toResponse(cancelRemaining(orderId, why, cashier, true));
        audit.record("ORDER_REFUND", "order", orderId, Map.of("reason", why));
        return response;
    }

    /** Отмена неоплаченного заказа с причиной (решение AT-03 №20); оплаченный — только через возврат. */
    @Transactional
    public StaffOrderResponse cancel(Long orderId, String reason, String cashier) {
        StaffOrderResponse response = toResponse(cancelRemaining(orderId, reason, cashier, false));
        audit.record("ORDER_CANCEL", "order", orderId, Map.of("reason", reason));
        return response;
    }

    /**
     * Назначить курьера (ТЗ С4, AT-08): курьер — только активный из справочника (нет → 404, выключен → 409),
     * его имя и телефон сохраняются снимком в доставке — гость видит их на странице заказа.
     */
    @Transactional
    public StaffOrderResponse assignCourier(Long orderId, Long courierId, String cashier) {
        CourierDirectory.Courier courier = couriers.activeCourier(courierId);
        StaffOrderResponse response =
                toResponse(statusService.sendToCourier(orderId, courier.id(), courier.name(), courier.phone(), cashier));
        audit.record("COURIER_ASSIGN", "order", orderId, Map.of("courierId", courier.id()));
        return response;
    }

    /** «Доставлено»: заказ завершён (наличная доставка — только после «Оплачено»). */
    @Transactional
    public StaffOrderResponse delivered(Long orderId, String cashier) {
        return toResponse(statusService.delivered(orderId, cashier));
    }

    private Order cancelRemaining(Long orderId, String reason, String cashier, boolean refund) {
        // первая загрузка заказа в транзакции — под блокировкой, как требует OrderStatusService
        Order order = orders.findByIdForUpdate(orderId).orElseThrow(() -> new NotFoundException("Заказ не найден"));
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new ConflictException("Заказ уже отменён");
        }
        boolean paid = order.getPaymentStatus() == PaymentStatus.PAID;
        if (refund && !paid) {
            throw new ConflictException("Заказ не оплачен: возвращать нечего, используйте отмену");
        }
        if (!refund && paid) {
            throw new ConflictException("Заказ оплачен: используйте возврат");
        }
        List<Long> open = order.getVenueOrders().stream()
                .filter(v -> v.getStatus() != VenueOrderStatus.CANCELLED && v.getStatus() != VenueOrderStatus.HANDED_OVER)
                .map(VenueOrder::getId)
                .toList();
        if (open.isEmpty()) {
            throw new ConflictException("Всё уже выдано: отменять нечего");
        }
        open.forEach(id -> statusService.cancel(id, reason.strip(), cashier));
        return order;
    }

    private StaffOrderResponse toResponse(Order order) {
        return StaffOrderResponse.from(order, numbers.format(order.getNumber()),
                payments.findLastIdByOrderId(order.getId()));
    }
}
