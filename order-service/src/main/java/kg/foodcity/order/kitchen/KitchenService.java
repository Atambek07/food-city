package kg.foodcity.order.kitchen;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import kg.foodcity.order.audit.AuditService;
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
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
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
    private final SettingService settings;

    private final AuditService audit;

    public KitchenService(VenueOrderRepository venueOrderRepository, OrderRepository orderRepository,
            OrderStatusService statusService, OrderNumberService numbers, OwnershipGuard ownershipGuard,
            ApplicationEventPublisher events, Clock clock, SettingService settings, AuditService audit) {
        this.audit = audit;
        this.venueOrderRepository = venueOrderRepository;
        this.orderRepository = orderRepository;
        this.statusService = statusService;
        this.numbers = numbers;
        this.ownershipGuard = ownershipGuard;
        this.events = events;
        this.clock = clock;
        this.settings = settings;
    }

    /**
     * Подзаказы своей точки. {@code status} — одна колонка; выданные и отменённые — только те, что выданы или
     * отменены в текущий рабочий день (по журналу статусов, а не по дню заказа: предзаказ мог быть сделан раньше).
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
            found = venueOrderRepository.findForKitchenSince(venueId, status, status.name(), workdayStart());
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
     * Подзаказ уже {@code READY} — идемпотентный ответ без изменений.
     */
    public KitchenTicket ready(Long venueOrderId, Station station, String cook) {
        return ready(venueOrderId, station, null, cook);
    }

    /** {@code item} (R3b) — готова одна позиция; подзаказ {@code READY}, когда готовы все. */
    public KitchenTicket ready(Long venueOrderId, Station station, Long itemId, String cook) {
        Long orderId = checkOwnVenue(venueOrderId);
        if (station == null && itemId == null) {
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
        List<OrderItem> ofStation = venueOrder.getItems().stream()
                .filter(i -> itemId != null ? i.getId().equals(itemId) : i.getStation() == station).toList();
        if (ofStation.isEmpty()) {
            throw new BadRequestException(itemId != null ? "В подзаказе нет такой позиции" : "В подзаказе нет позиций цеха " + station);
        }
        // соседний цех уже закрыл подзаказ (все позиции готовы): повтор нажатия — не ошибка
        if (venueOrder.getStatus() == VenueOrderStatus.READY) {
            return ticket(venueOrder);
        }
        if (venueOrder.getStatus() != VenueOrderStatus.COOKING) {
            throw new ConflictException("Подзаказ в статусе " + venueOrder.getStatus() + ": отмечать позиции можно, пока он готовится");
        }
        OffsetDateTime now = now();
        ofStation.forEach(item -> item.markReady(now));
        if (venueOrder.getItems().stream().allMatch(i -> i.getReadyAt() != null)) {
            return ticket(statusService.markReady(venueOrderId, cook));
        }
        // статус не изменился, но другие планшеты точки должны увидеть готовые позиции
        events.publishEvent(new OrderChangedEvent(orderId, List.of(venueOrderId)));
        return ticket(venueOrder);
    }

    /** {@code READY → HANDED_OVER}; неоплаченный заказ «с собой» не выдаётся (409, правило в OrderStatusService). */
    public KitchenTicket handOver(Long venueOrderId, String cook) {
        checkOwnVenue(venueOrderId);
        return ticket(statusService.handOver(venueOrderId, cook));
    }

    /** Задержка своей точки (R3): +минуты к времени готовности и причина; в журнал. */
    public KitchenTicket delay(Long venueOrderId, int addMinutes, String reason, String cook) {
        checkOwnVenue(venueOrderId);
        KitchenTicket ticket = ticket(statusService.delay(venueOrderId, addMinutes, reason.strip(), cook));
        audit.record("ETA_DELAY", "venue_order", venueOrderId, Map.of("addMinutes", addMinutes, "reason", reason.strip()));
        return ticket;
    }

    /** Откат ошибочного статуса на один шаг с причиной (R3c); причина — в журнал действий. */
    public KitchenTicket rollback(Long venueOrderId, String reason, String cook) {
        checkOwnVenue(venueOrderId);
        VenueOrder venueOrder = statusService.rollback(venueOrderId, cook);
        audit.record("STATUS_ROLLBACK", "venue_order", venueOrderId,
                Map.of("to", venueOrder.getStatus().name(), "reason", reason.strip()));
        return ticket(venueOrder);
    }

    /** Отмена с причиной на любом этапе до выдачи (ТЗ §10). */
    public KitchenTicket cancel(Long venueOrderId, String reason, String cook) {
        checkOwnVenue(venueOrderId);
        KitchenTicket ticket = ticket(statusService.cancel(venueOrderId, reason.strip(), cook));
        audit.record("VENUE_ORDER_CANCEL", "venue_order", venueOrderId, Map.of("reason", reason.strip()));
        return ticket;
    }

    /** Чужая точка → 403 (order.yaml: «только подзаказы своей точки, иначе 403»), нет подзаказа → 404. */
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

    /** Начало текущего рабочего дня (⚠ {@code workday.start}, по умолчанию 05:00 по Бишкеку). */
    private OffsetDateTime workdayStart() {
        return numbers.businessDate(now()).atTime(settings.getTime(SettingKey.WORKDAY_START))
                .atZone(clock.getZone()).toOffsetDateTime();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
