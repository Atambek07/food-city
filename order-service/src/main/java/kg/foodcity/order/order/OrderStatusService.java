package kg.foodcity.order.order;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * State machine подзаказа (ТЗ §10): единственное место, где меняется статус. Каждый переход проверяется по
 * {@link VenueOrderStatus#canMoveTo}, запрещённый → 409; пишется журнал {@code status_history}; статус заказа
 * пересчитывается ({@link OrderStatus#derive}). Одновременные изменения ловит {@code @Version} (→ 409).
 * <p>
 * Методы вызывают кухня (AT-05), официант и касса (AT-07), оплата (AT-06); {@code changedBy} — id сотрудника из
 * JWT, {@code GUEST} или {@code SYSTEM}. Каждый переход сначала блокирует строку заказа ({@link #lockOrder}).
 * Проверку владения точкой делают их контроллеры (OwnershipGuard).
 */
@Service
@Transactional
public class OrderStatusService {

    public static final String SYSTEM = "SYSTEM";

    private final OrderRepository orderRepository;
    private final VenueOrderRepository venueOrderRepository;
    private final StatusHistoryRepository historyRepository;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public OrderStatusService(OrderRepository orderRepository, VenueOrderRepository venueOrderRepository,
            StatusHistoryRepository historyRepository, Clock clock, ApplicationEventPublisher events) {
        this.orderRepository = orderRepository;
        this.venueOrderRepository = venueOrderRepository;
        this.historyRepository = historyRepository;
        this.clock = clock;
        this.events = events;
    }

    /**
     * Заказ оплачен (онлайн — callback банка, на месте — «Оплачено» официанта или кассира): ждущие оплаты
     * подзаказы уходят на кухню ({@code NEW}), оплаченный предзаказ ждёт своего времени ({@code SCHEDULED}).
     */
    public Order markPaid(Long orderId, String changedBy) {
        Order order = lockOrder(orderId);
        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            throw new ConflictException("Заказ уже оплачен");
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new ConflictException("Заказ отменён");
        }
        order.setPaymentStatus(PaymentStatus.PAID);
        // метка «не оплачено» меняется у всех живых подзаказов (WebSocket, AT-05)
        events.publishEvent(new OrderChangedEvent(orderId, order.getVenueOrders().stream()
                .filter(v -> v.getStatus() != VenueOrderStatus.CANCELLED).map(VenueOrder::getId).toList()));
        VenueOrderStatus next = order.getType() == OrderType.PREORDER ? VenueOrderStatus.SCHEDULED : VenueOrderStatus.NEW;
        order.getVenueOrders().stream()
                .filter(v -> v.getStatus() == VenueOrderStatus.AWAITING_PAYMENT)
                .forEach(v -> move(v, next, changedBy));
        syncOrderStatus(order, changedBy);
        return order;
    }

    /** Время предзаказа подошло: {@code SCHEDULED → NEW}, подзаказ появляется на кухне. */
    public VenueOrder release(Long venueOrderId, String changedBy) {
        return change(venueOrderId, VenueOrderStatus.NEW, changedBy);
    }

    /**
     * Планировщик предзаказов (AT-09a): то же, что {@link #release}, но если подзаказ уже не {@code SCHEDULED}
     * (пока ждали блокировку, его отменили или выпустили) — ничего не делает, без 409.
     */
    public void releaseIfScheduled(Long venueOrderId, String changedBy) {
        VenueOrder venueOrder = findLocked(venueOrderId);
        if (venueOrder.getStatus() == VenueOrderStatus.SCHEDULED) {
            moveAndSync(venueOrder, VenueOrderStatus.NEW, changedBy);
        }
    }

    /** Повар принял подзаказ и подтвердил или изменил время готовности (ТЗ §3): {@code NEW → COOKING}. */
    public VenueOrder accept(Long venueOrderId, int etaMinutes, String changedBy) {
        if (etaMinutes <= 0) {
            throw new BadRequestException("Время готовности должно быть больше 0 минут");
        }
        VenueOrder venueOrder = change(venueOrderId, VenueOrderStatus.COOKING, changedBy);
        venueOrder.setEtaMinutes(etaMinutes);
        venueOrder.setAcceptedAt(now());
        return venueOrder;
    }

    /**
     * Задержка (R3, ТЗ v1.0 §6.6, §9.3): готовящийся подзаказ получает ещё {@code addMinutes} к времени готовности и
     * причину. Статус не меняется; гость, кухня и официант получают обновление через {@link OrderChangedEvent}.
     */
    public VenueOrder delay(Long venueOrderId, int addMinutes, String reason, String changedBy) {
        VenueOrder venueOrder = findLocked(venueOrderId);
        if (venueOrder.getStatus() != VenueOrderStatus.COOKING) {
            throw new ConflictException("Продлить время можно только у готовящегося заказа");
        }
        venueOrder.delay(addMinutes, reason, now());
        events.publishEvent(new OrderChangedEvent(venueOrder.getOrder().getId(), List.of(venueOrderId)));
        return venueOrder;
    }

    /** {@code COOKING → READY}. */
    public VenueOrder markReady(Long venueOrderId, String changedBy) {
        VenueOrder venueOrder = change(venueOrderId, VenueOrderStatus.READY, changedBy);
        venueOrder.setReadyAt(now());
        return venueOrder;
    }

    /**
     * Выдано гостю, подано официантом или передано курьеру: {@code READY → HANDED_OVER}. Неоплаченный заказ
     * «с собой» и предзаказ без брони выдать нельзя (ТЗ §3 «выдать можно только после оплаты»); за столом гость
     * платит официанту после подачи, доставку за наличные оплачивают курьеру (решение AT-00 №13).
     */
    public VenueOrder handOver(Long venueOrderId, String changedBy) {
        VenueOrder venueOrder = findLocked(venueOrderId);
        Order order = venueOrder.getOrder();
        boolean paidAtPickup = order.getType() == OrderType.PICKUP
                || (order.getType() == OrderType.PREORDER && order.getReservationId() == null);
        if (paidAtPickup && order.getPaymentStatus() != PaymentStatus.PAID) {
            throw new ConflictException("Заказ не оплачен: сначала примите оплату");
        }
        moveAndSync(venueOrder, VenueOrderStatus.HANDED_OVER, changedBy);
        venueOrder.setHandedAt(now());
        return venueOrder;
    }

    /**
     * Доставка: кассир назначил курьера (ТЗ С4, AT-08): {@code READY_FOR_DELIVERY → OUT_FOR_DELIVERY}, все готовые
     * подзаказы {@code HANDED_OVER} («передано курьеру»). Онлайн-заказ — только оплаченный; наличные платят курьеру,
     * поэтому {@code CASH} можно отправить без оплаты (решение AT-00 №13).
     */
    public Order sendToCourier(Long orderId, Long courierId, String courierName, String courierPhone, String changedBy) {
        Order order = lockOrder(orderId);
        if (order.getType() != OrderType.DELIVERY) {
            throw new ConflictException("Это не доставка: курьера назначают только на доставку");
        }
        if (order.getStatus() != OrderStatus.READY_FOR_DELIVERY) {
            throw new ConflictException(order.getStatus() == OrderStatus.OUT_FOR_DELIVERY
                    ? "Курьер уже назначен" : "Заказ ещё не готов к отправке (статус " + order.getStatus() + ")");
        }
        if (order.getPaymentStatus() != PaymentStatus.PAID && order.getPaymentMethod() != PaymentMethod.CASH) {
            throw new ConflictException("Заказ не оплачен: онлайн-заказ отправляют только после оплаты");
        }
        OffsetDateTime at = now();
        order.getDelivery().sendWith(courierId, courierName, courierPhone, at);
        order.getVenueOrders().stream()
                .filter(v -> v.getStatus() == VenueOrderStatus.READY)
                .forEach(v -> {
                    move(v, VenueOrderStatus.HANDED_OVER, changedBy);
                    v.setHandedAt(at);
                });
        syncOrderStatus(order, changedBy);
        return order;
    }

    /**
     * «Доставлено» (ТЗ С4: курьер звонит кассиру): {@code OUT_FOR_DELIVERY → COMPLETED}. Наличная доставка — только
     * после отметки оплаты (решение AT-00 №13): иначе деньги курьера потеряются в отчётах.
     */
    public Order delivered(Long orderId, String changedBy) {
        Order order = lockOrder(orderId);
        if (order.getStatus() != OrderStatus.OUT_FOR_DELIVERY) {
            throw new ConflictException("Заказ не в пути (статус " + order.getStatus() + ")");
        }
        if (order.getPaymentStatus() != PaymentStatus.PAID) {
            throw new ConflictException("Сначала отметьте оплату: курьер привёз наличные");
        }
        order.getDelivery().markDelivered(now());
        order.setStatus(OrderStatus.COMPLETED);
        historyRepository.save(new StatusHistory(order.getId(), null, OrderStatus.OUT_FOR_DELIVERY.name(),
                OrderStatus.COMPLETED.name(), changedBy, now()));
        events.publishEvent(new StatusChangedEvent(order.getId(), null, OrderStatus.COMPLETED.name()));
        return order;
    }

    /**
     * Откат ошибочного статуса на один шаг (R3c): {@code READY → COOKING} (позиции снова не готовы) и
     * {@code HANDED_OVER → READY}. Закрытый заказ и доставку, уже переданную курьеру, не откатываем: деньги и курьер
     * живут своей жизнью. Причину пишет в журнал действий вызывающий.
     */
    public VenueOrder rollback(Long venueOrderId, String changedBy) {
        VenueOrder venueOrder = findLocked(venueOrderId);
        Order order = venueOrder.getOrder();
        VenueOrderStatus from = venueOrder.getStatus();
        VenueOrderStatus target = from.rollbackTarget();
        if (target == null) {
            throw new ConflictException("Откатить можно только «Готово» или «Выдано»");
        }
        if (order.getStatus() == OrderStatus.COMPLETED) {
            throw new ConflictException("Заказ уже закрыт: откатить нельзя");
        }
        if (from == VenueOrderStatus.HANDED_OVER && order.getType() == OrderType.DELIVERY) {
            throw new ConflictException("Заказ уже у курьера: откатить нельзя");
        }
        if (target == VenueOrderStatus.COOKING) {
            venueOrder.setReadyAt(null);
            venueOrder.getItems().forEach(OrderItem::clearReady);
        } else {
            venueOrder.setHandedAt(null);
        }
        apply(venueOrder, target, changedBy);
        syncOrderStatus(order, changedBy);
        return venueOrder;
    }

    /** Приоритет (R3c): «Срочно» — только пока подзаказ не готов; кухня увидит его первым. */
    public VenueOrder setRush(Long venueOrderId, boolean rush) {
        VenueOrder venueOrder = findLocked(venueOrderId);
        if (!VenueOrderStatus.RUSHABLE.contains(venueOrder.getStatus())) {
            throw new ConflictException("Подзаказ уже готов или закрыт: приоритет не нужен");
        }
        venueOrder.setRush(rush);
        events.publishEvent(new OrderChangedEvent(venueOrder.getOrder().getId(), List.of(venueOrderId)));
        return venueOrder;
    }

    /** Кассир или повар отменяет подзаказ с причиной на любом этапе до выдачи (ТЗ §10). */
    public VenueOrder cancel(Long venueOrderId, String reason, String changedBy) {
        VenueOrder venueOrder = change(venueOrderId, VenueOrderStatus.CANCELLED, changedBy);
        venueOrder.setCancelReason(reason);
        events.publishEvent(new VenueOrdersCancelled(venueOrder.getOrder().getId(), List.of(venueOrderId)));
        return venueOrder;
    }

    /**
     * Гость отменяет весь заказ, только пока кухня не приняла ни один подзаказ (ТЗ §3).
     * Возврат денег за оплаченный заказ делает модуль оплаты по событию {@link VenueOrdersCancelled} (AT-06);
     * промокод возвращает PromoService по тому же событию (AT-14a), баллы — AT-14b [Э2].
     */
    public Order cancelByGuest(Long orderId) {
        Order order = lockOrder(orderId);
        List<VenueOrder> alive = order.getVenueOrders().stream()
                .filter(v -> v.getStatus() != VenueOrderStatus.CANCELLED)
                .toList();
        if (alive.isEmpty()) {
            throw new ConflictException("Заказ уже отменён");
        }
        if (alive.stream().allMatch(v -> v.getStatus() == VenueOrderStatus.HANDED_OVER)) {
            throw new ConflictException("Заказ уже выдан");
        }
        if (alive.stream().anyMatch(v -> !VenueOrderStatus.GUEST_CANCELLABLE.contains(v.getStatus()))) {
            throw new ConflictException("Кухня уже приняла заказ, отменить нельзя");
        }
        alive.forEach(v -> move(v, VenueOrderStatus.CANCELLED, OrderService.GUEST));
        syncOrderStatus(order, OrderService.GUEST);
        events.publishEvent(new VenueOrdersCancelled(orderId, alive.stream().map(VenueOrder::getId).toList()));
        return order;
    }

    private VenueOrder change(Long venueOrderId, VenueOrderStatus target, String changedBy) {
        VenueOrder venueOrder = findLocked(venueOrderId);
        moveAndSync(venueOrder, target, changedBy);
        return venueOrder;
    }

    /**
     * Подзаказ под блокировкой строки заказа. Порядок везде один: сначала {@code orders} (FOR UPDATE), потом его
     * подзаказы — взаимной блокировки нет, а пересчёт статуса заказа видит свежие статусы соседних подзаказов
     * (иначе две параллельные выдачи разных точек оставили бы заказ ACTIVE навсегда).
     */
    private VenueOrder findLocked(Long venueOrderId) {
        Long orderId = venueOrderRepository.findOrderIdById(venueOrderId)
                .orElseThrow(() -> new NotFoundException("Подзаказ не найден"));
        return lockOrder(orderId).getVenueOrders().stream()
                .filter(v -> v.getId().equals(venueOrderId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Подзаказ не найден"));
    }

    /**
     * Блокирует заказ до конца транзакции. Должна быть первой загрузкой заказа в транзакции: подзаказы читаются
     * уже после блокировки и потому свежие.
     */
    private Order lockOrder(Long orderId) {
        return orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new NotFoundException("Заказ не найден"));
    }

    private void moveAndSync(VenueOrder venueOrder, VenueOrderStatus target, String changedBy) {
        move(venueOrder, target, changedBy);
        syncOrderStatus(venueOrder.getOrder(), changedBy);
    }

    private void move(VenueOrder venueOrder, VenueOrderStatus target, String changedBy) {
        VenueOrderStatus from = venueOrder.getStatus();
        if (!from.canMoveTo(target)) {
            throw new ConflictException("Подзаказ в статусе " + from + ", перевести в " + target + " нельзя");
        }
        apply(venueOrder, target, changedBy);
    }

    /** Смена статуса без проверки перехода: её делают {@link #move} (вперёд) и {@link #rollback} (на шаг назад). */
    private void apply(VenueOrder venueOrder, VenueOrderStatus target, String changedBy) {
        VenueOrderStatus from = venueOrder.getStatus();
        venueOrder.setStatus(target);
        // WebSocket (AT-05): кухня не видела неоплаченный онлайн-подзаказ — его отмену ей не шлём
        boolean kitchenSawIt = from != VenueOrderStatus.AWAITING_PAYMENT;
        events.publishEvent(new OrderChangedEvent(venueOrder.getOrder().getId(),
                kitchenSawIt || target != VenueOrderStatus.CANCELLED ? List.of(venueOrder.getId()) : List.of()));
        historyRepository.save(new StatusHistory(venueOrder.getOrder().getId(), venueOrder.getId(), from.name(),
                target.name(), changedBy, now()));
        events.publishEvent(new StatusChangedEvent(venueOrder.getOrder().getId(), venueOrder.getId(), target.name()));
    }

    /**
     * Заказ пишется в БД, только если его статус реально изменился: повара разных точек не мешают друг другу.
     */
    private void syncOrderStatus(Order order, String changedBy) {
        OrderStatus from = order.getStatus();
        OrderStatus to = OrderStatus.derive(order.getType(), from, order.getPaymentStatus() == PaymentStatus.PAID,
                order.getVenueOrders().stream().map(VenueOrder::getStatus).toList());
        if (to != from) {
            order.setStatus(to);
            historyRepository.save(new StatusHistory(order.getId(), null, from.name(), to.name(), changedBy, now()));
            events.publishEvent(new StatusChangedEvent(order.getId(), null, to.name()));
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
