package kg.foodcity.order.kitchen;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.security.OwnershipGuard;
import kg.foodcity.order.kitchen.dto.KitchenTicket;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderChangedEvent;
import kg.foodcity.order.order.OrderItem;
import kg.foodcity.order.order.OrderNumberService;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.OrderStatusService;
import kg.foodcity.order.order.Station;
import kg.foodcity.order.order.VenueOrder;
import kg.foodcity.order.order.VenueOrderRepository;
import kg.foodcity.order.order.VenueOrderStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Экран кухни (ТЗ §6.2, §6.11): подзаказы своей точки, фильтр по цеху, переходы через {@link OrderStatusService}.
 * <p>
 * Владение (повар и менеджер — только своя точка, ТЗ §4) проверяется по {@code venue_id} без загрузки подзаказа:
 * сам подзаказ впервые читается уже под блокировкой заказа в {@link OrderStatusService}, иначе соседние подзаказы
 * были бы прочитаны до блокировки и устарели (javadoc {@code lockOrder}).
 * <p>
 * Бар этажа: цех напитков ({@code BAR_1..3}) выбран при создании заказа по залу стола, доставка и «с собой» —
 * {@code BAR_1} (AT-04a, ТЗ §3). Бармен этажа открывает экран точки «Напитки» с {@code station=BAR_N}.
 */
@Service
@Transactional
public class KitchenService {

    /** Без фильтра статуса: вкладка «Запланированные» и колонки Новые / Готовятся / Готовы. */
    private static final Set<VenueOrderStatus> ACTIVE = EnumSet.of(VenueOrderStatus.SCHEDULED, VenueOrderStatus.NEW,
            VenueOrderStatus.COOKING, VenueOrderStatus.READY);

    private final VenueOrderRepository venueOrderRepository;
    private final OrderRepository orderRepository;
    private final OrderStatusService statusService;
    private final OrderNumberService numbers;
    private final OwnershipGuard ownershipGuard;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public KitchenService(VenueOrderRepository venueOrderRepository, OrderRepository orderRepository,
            OrderStatusService statusService, OrderNumberService numbers, OwnershipGuard ownershipGuard,
            ApplicationEventPublisher events, Clock clock) {
        this.venueOrderRepository = venueOrderRepository;
        this.orderRepository = orderRepository;
        this.statusService = statusService;
        this.numbers = numbers;
        this.ownershipGuard = ownershipGuard;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Подзаказы своей точки. {@code status} — одна колонка; выданные и отменённые — только за текущий рабочий день.
     * {@code station} — планшет одного цеха: подзаказы, где есть его позиции, и только эти позиции.
     */
    @Transactional(readOnly = true)
    public List<KitchenTicket> list(VenueOrderStatus status, Station station) {
        Long venueId = ownershipGuard.currentVenueId();
        List<VenueOrder> found;
        if (status == null) {
            found = venueOrderRepository.findForKitchen(venueId, ACTIVE);
        } else if (status == VenueOrderStatus.AWAITING_PAYMENT) {
            throw new BadRequestException("Неоплаченные онлайн-заказы кухне не показываются");
        } else if (ACTIVE.contains(status)) {
            found = venueOrderRepository.findForKitchen(venueId, Set.of(status));
        } else {
            found = venueOrderRepository.findForKitchenOnDay(venueId, status, numbers.businessDate(now()));
        }
        Predicate<OrderItem> ofStation = item -> station == null || item.getStation() == station;
        return found.stream()
                .filter(v -> v.getItems().stream().anyMatch(ofStation))
                .map(v -> KitchenTicket.from(v, numbers.format(v.getOrder().getNumber()), ofStation))
                .toList();
    }

    /** {@code NEW → COOKING} с временем готовности. */
    public KitchenTicket accept(Long venueOrderId, int etaMinutes, String cook) {
        checkOwnVenue(venueOrderId);
        return ticket(statusService.accept(venueOrderId, etaMinutes, cook));
    }

    /**
     * Без {@code station} — готов весь подзаказ ({@code COOKING → READY}), все позиции отмечаются готовыми.
     * С {@code station} — готовы позиции этого цеха; подзаказ становится {@code READY}, когда готовы все (ТЗ §6.2).
     */
    public KitchenTicket ready(Long venueOrderId, Station station, String cook) {
        Long orderId = checkOwnVenue(venueOrderId);
        if (station == null) {
            VenueOrder venueOrder = statusService.markReady(venueOrderId, cook);
            venueOrder.getItems().forEach(item -> item.markReady(venueOrder.getReadyAt()));
            return ticket(venueOrder);
        }
        // первая загрузка заказа в транзакции — под блокировкой, как требует OrderStatusService
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new NotFoundException("Заказ не найден"));
        VenueOrder venueOrder = order.getVenueOrders().stream()
                .filter(v -> v.getId().equals(venueOrderId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Подзаказ не найден"));
        if (venueOrder.getStatus() != VenueOrderStatus.COOKING) {
            throw new ConflictException("Подзаказ в статусе " + venueOrder.getStatus() + ": отмечать позиции можно, пока он готовится");
        }
        List<OrderItem> ofStation = venueOrder.getItems().stream().filter(i -> i.getStation() == station).toList();
        if (ofStation.isEmpty()) {
            throw new BadRequestException("В подзаказе нет позиций цеха " + station);
        }
        OffsetDateTime now = now();
        ofStation.forEach(item -> item.markReady(now));
        if (venueOrder.getItems().stream().allMatch(i -> i.getReadyAt() != null)) {
            return ticket(statusService.markReady(venueOrderId, cook));
        }
        // статус не изменился, но другие планшеты точки должны увидеть готовые позиции
        events.publishEvent(new OrderChangedEvent(orderId));
        return ticket(venueOrder);
    }

    /** {@code READY → HANDED_OVER}; неоплаченный заказ «с собой» не выдаётся (409, правило в OrderStatusService). */
    public KitchenTicket handOver(Long venueOrderId, String cook) {
        checkOwnVenue(venueOrderId);
        return ticket(statusService.handOver(venueOrderId, cook));
    }

    /** Отмена с причиной на любом этапе до выдачи (ТЗ §10). */
    public KitchenTicket cancel(Long venueOrderId, String reason, String cook) {
        checkOwnVenue(venueOrderId);
        return ticket(statusService.cancel(venueOrderId, reason.strip(), cook));
    }

    /** Чужая точка → 403, нет подзаказа → 404. Возвращает id заказа. */
    private Long checkOwnVenue(Long venueOrderId) {
        Long venueId = venueOrderRepository.findVenueIdById(venueOrderId)
                .orElseThrow(() -> new NotFoundException("Подзаказ не найден"));
        ownershipGuard.checkVenue(venueId);
        return venueOrderRepository.findOrderIdById(venueOrderId)
                .orElseThrow(() -> new NotFoundException("Подзаказ не найден"));
    }

    private KitchenTicket ticket(VenueOrder venueOrder) {
        return KitchenTicket.from(venueOrder, numbers.format(venueOrder.getOrder().getNumber()));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
