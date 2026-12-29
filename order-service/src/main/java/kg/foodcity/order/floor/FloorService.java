package kg.foodcity.order.floor;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import kg.foodcity.order.audit.AuditService;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.security.HallScope;
import kg.foodcity.order.common.ws.WsEvent;
import kg.foodcity.order.order.OrderNumberService;
import kg.foodcity.order.order.VenueOrder;
import kg.foodcity.order.order.VenueOrderRepository;
import kg.foodcity.order.order.VenueOrderStatus;
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
import kg.foodcity.order.shift.ShiftService;
import kg.foodcity.order.shift.StaffShift;
import kg.foodcity.order.shift.StaffShiftRepository;
import kg.foodcity.order.staffrequest.StaffRequest;
import kg.foodcity.order.staffrequest.StaffRequestService;
import kg.foodcity.order.staffrequest.StaffRequestService.RequestView;
import kg.foodcity.order.visit.TableVisit;
import kg.foodcity.order.visit.TableVisitRepository;
import kg.foodcity.order.visit.VisitService;
import kg.foodcity.order.visit.VisitService.VisitSummary;
import kg.foodcity.order.visit.VisitStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Операционный центр «Зал» (R6, ТЗ v1.0 §6.7): столы зала с официантами, официанты на смене, предупреждения, запросы и
 * поручения. Предупреждения вычисляются из текущего состояния при каждом запросе — отдельной таблицы и планировщика
 * нет: проблема исчезает из списка, как только её устранили. Пороги — настройки {@code alert.*} ⚠.
 */
@Service
public class FloorService {

    public enum AlertType {
        BILL_WAITING, READY_WAITING, ORDER_LATE, KITCHEN_ESCALATION, NO_ORDER, STAFF_CALL, HANDOVER_EXPIRED,
        WAITER_OVERLOADED, TASK_OVERDUE, GUEST_CALL, GUEST_BILL, GUEST_WISH
    }

    public enum Severity { WARN, CRITICAL }

    public record Alert(AlertType type, Severity severity, Long visitId, String tableNumber, long minutes, Long refId,
            Long venueId, String who, String text) {
    }

    public record FloorTable(VisitSummary visit, String waiterName) {
    }

    /** {@code coverName} — кто подменяет официанта на перерыве (если он назвал подменяющего). */
    public record FloorWaiter(Long userId, String name, StaffShift.Status status, long tables, String coverName) {
    }

    /** Кассир или повар на смене: им тоже можно дать поручение (смены у них без зала). */
    public record FloorStaff(Long userId, String name, String role, StaffShift.Status status) {
    }

    public record FloorView(Long hallId, OffsetDateTime at, List<FloorTable> tables, List<FloorWaiter> waiters,
            List<FloorStaff> staff, List<Alert> alerts, List<RequestView> requests) {
    }

    public record Reassign(Long waiterId) {
    }

    private static final EnumSet<VenueOrderStatus> WATCHED = EnumSet.of(VenueOrderStatus.COOKING, VenueOrderStatus.READY);

    private final VisitService visitService;
    private final TableVisitRepository visits;
    private final VenueOrderRepository venueOrders;
    private final StaffShiftRepository shifts;
    private final ShiftService shiftService;
    private final StaffRequestService requests;
    private final SettingService settings;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final OrderNumberService numbers;
    private final Clock clock;

    public FloorService(VisitService visitService, TableVisitRepository visits, VenueOrderRepository venueOrders,
            StaffShiftRepository shifts, ShiftService shiftService, StaffRequestService requests, SettingService settings,
            AuditService audit, ApplicationEventPublisher events, OrderNumberService numbers, Clock clock) {
        this.shiftService = shiftService;
        this.numbers = numbers;
        this.visitService = visitService;
        this.visits = visits;
        this.venueOrders = venueOrders;
        this.shifts = shifts;
        this.requests = requests;
        this.settings = settings;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public FloorView overview(Long hallId, Jwt admin) {
        if (hallId == null) {
            throw new BadRequestException("Укажите зал");
        }
        HallScope.check(admin, hallId);
        OffsetDateTime now = OffsetDateTime.now(clock);
        Map<Long, StaffShift> waiters = shifts.findOpenWaitersInHall(hallId).stream()
                .collect(Collectors.toMap(StaffShift::getUserId, Function.identity(), (a, b) -> a));
        List<VisitSummary> active = visitService.listHall(hallId);
        Map<Long, Long> tablesPer = active.stream().filter(v -> v.waiterId() != null)
                .collect(Collectors.groupingBy(VisitSummary::waiterId, Collectors.counting()));
        List<StaffRequest> hallRequests = requests.forFloor(hallId);

        List<Alert> alerts = new ArrayList<>();
        Duration billWait = settings.getDuration(SettingKey.ALERT_BILL_WAIT);
        Duration noOrderWait = settings.getDuration(SettingKey.ALERT_NO_ORDER_WAIT);
        for (VisitSummary v : active) {
            String waiter = name(waiters.get(v.waiterId()), v.waiterId());
            if (v.status() == VisitStatus.BILL_REQUESTED && v.billRequestedAt() != null
                    && overdue(v.billRequestedAt(), billWait, now)) {
                alerts.add(new Alert(AlertType.BILL_WAITING, Severity.WARN, v.id(), v.tableNumber(),
                        minutes(v.billRequestedAt(), now), null, null, waiter, null));
            }
            if (v.status() == VisitStatus.OPEN && v.ordersCount() == 0 && overdue(v.openedAt(), noOrderWait, now)) {
                alerts.add(new Alert(AlertType.NO_ORDER, Severity.WARN, v.id(), v.tableNumber(),
                        minutes(v.openedAt(), now), null, null, waiter, null));
            }
        }
        Duration readyWait = settings.getDuration(SettingKey.ALERT_READY_WAIT);
        // shortcut: окно 12 ч вместо рабочего дня — забытые вчерашние подзаказы не должны висеть в предупреждениях
        for (VenueOrder vo : venueOrders.findInHall(hallId, WATCHED, now.minusHours(12))) {
            String table = vo.getOrder().getTableNumber();
            Long visitId = vo.getOrder().getVisitId();
            if (vo.getStatus() == VenueOrderStatus.READY && vo.getOrder().isServeToTable() && vo.getReadyAt() != null
                    && overdue(vo.getReadyAt(), readyWait, now)) {
                alerts.add(new Alert(AlertType.READY_WAITING, Severity.WARN, visitId, table, minutes(vo.getReadyAt(), now),
                        vo.getId(), vo.getVenueId(), null, numbers.format(vo.getOrder().getNumber())));
            }
            if (vo.getStatus() == VenueOrderStatus.COOKING && vo.getAcceptedAt() != null && vo.getEtaMinutes() != null) {
                OffsetDateTime due = vo.getAcceptedAt().plusMinutes(vo.getEtaMinutes());
                if (now.isAfter(due)) {
                    // повторная просрочка после продления — эскалация кухни (ТЗ v1.0 §9.10)
                    boolean escalated = vo.getDelayedAt() != null;
                    alerts.add(new Alert(escalated ? AlertType.KITCHEN_ESCALATION : AlertType.ORDER_LATE,
                            escalated ? Severity.CRITICAL : Severity.WARN, visitId, table, minutes(due, now), vo.getId(),
                            vo.getVenueId(), null, numbers.format(vo.getOrder().getNumber())));
                }
            }
        }
        Duration guestWait = settings.getDuration(SettingKey.ALERT_GUEST_WAIT);
        Map<Long, VisitSummary> visitById = active.stream().collect(Collectors.toMap(VisitSummary::id, Function.identity()));
        for (StaffRequest r : hallRequests) {
            String table = r.getVisitId() == null || !visitById.containsKey(r.getVisitId()) ? null
                    : visitById.get(r.getVisitId()).tableNumber();
            if (r.live() && (r.getType() == StaffRequest.Type.CALL_ADMIN || r.getType() == StaffRequest.Type.URGENT)) {
                alerts.add(new Alert(AlertType.STAFF_CALL,
                        r.getType() == StaffRequest.Type.URGENT ? Severity.CRITICAL : Severity.WARN, r.getVisitId(), table,
                        minutes(r.getCreatedAt(), now), r.getId(), null, r.getFromName(), r.getText()));
            }
            // R7: обращение гостя — сразу в ленте, критично после alert.guest_wait ⚠ без ответа
            if (r.live() && r.getType().guest()) {
                alerts.add(new Alert(AlertType.valueOf(r.getType().name()),
                        overdue(r.getCreatedAt(), guestWait, now) ? Severity.CRITICAL : Severity.WARN, r.getVisitId(), table,
                        minutes(r.getCreatedAt(), now), r.getId(), null, r.getToName(), r.getText()));
            }
            if (r.getType() == StaffRequest.Type.TASK && r.live() && r.getDueAt() != null && now.isAfter(r.getDueAt())) {
                alerts.add(new Alert(AlertType.TASK_OVERDUE, Severity.WARN, r.getVisitId(), table,
                        minutes(r.getDueAt(), now), r.getId(), null, r.getToName(), r.getText()));
            }
            // просроченная передача, пока стол у того же официанта: он хотел уйти от стола — нужен администратор
            if (r.getType() == StaffRequest.Type.HANDOVER && r.getStatus() == StaffRequest.Status.EXPIRED
                    && table != null && r.getFromUserId().equals(visitById.get(r.getVisitId()).waiterId())
                    && r.getResolvedAt() != null && r.getResolvedAt().isAfter(now.minusHours(1))) {
                alerts.add(new Alert(AlertType.HANDOVER_EXPIRED, Severity.CRITICAL, r.getVisitId(), table,
                        minutes(r.getResolvedAt(), now), r.getId(), null, r.getFromName(), r.getText()));
            }
        }
        int maxTables = settings.getInt(SettingKey.ALERT_WAITER_MAX_TABLES);
        List<FloorWaiter> staff = waiters.values().stream()
                .map(s -> new FloorWaiter(s.getUserId(), name(s, s.getUserId()), s.getStatus(),
                        tablesPer.getOrDefault(s.getUserId(), 0L), s.getStatus() == StaffShift.Status.ON_BREAK
                                ? shiftService.substituteFor(s.getUserId()).map(c -> name(waiters.get(c), c)).orElse(null)
                                : null))
                .sorted(Comparator.comparing(FloorWaiter::name)).toList();
        for (FloorWaiter w : staff) {
            if (w.tables() > maxTables) {
                alerts.add(new Alert(AlertType.WAITER_OVERLOADED, Severity.WARN, null, null, 0, w.userId(), null, w.name(),
                        String.valueOf(w.tables())));
            }
        }
        alerts.sort(Comparator.comparing(Alert::severity).reversed().thenComparing(Alert::minutes, Comparator.reverseOrder()));

        Long me = ShiftService.userId(admin);
        List<FloorTable> tables = active.stream()
                .map(v -> new FloorTable(v, v.waiterId() == null ? null : name(waiters.get(v.waiterId()), v.waiterId())))
                .toList();
        List<RequestView> requestViews = hallRequests.stream().map(r -> requests.viewFor(r, me)).toList();
        List<FloorStaff> support = shifts.findOpenSupportStaff().stream()
                .map(s -> new FloorStaff(s.getUserId(), name(s, s.getUserId()), s.getRole(), s.getStatus())).toList();
        return new FloorView(hallId, now, tables, staff, support, alerts, requestViews);
    }

    /** Администратор переназначает стол официанту своего зала на смене: сразу, без подтверждения (ТЗ v1.0 §6.7). */
    @Transactional
    public FloorTable reassign(Long visitId, Reassign body, Jwt admin) {
        if (body == null || body.waiterId() == null) {
            throw new BadRequestException("Укажите официанта");
        }
        TableVisit visit = visits.findForUpdate(visitId).orElseThrow(() -> new NotFoundException("Стол не найден"));
        HallScope.check(admin, visit.getHallId());
        if (visit.getStatus() == VisitStatus.CLOSED) {
            throw new ConflictException("Стол уже закрыт");
        }
        StaffShift target = shifts.findOpen(body.waiterId())
                .filter(s -> "WAITER".equals(s.getRole()) && visit.getHallId().equals(s.getHallId()))
                .orElseThrow(() -> new ConflictException("Этот официант не на смене в зале стола"));
        Long from = visit.getWaiterId();
        if (body.waiterId().equals(from)) {
            throw new ConflictException("Стол уже у этого официанта");
        }
        visit.handOverTo(body.waiterId());
        audit.record("VISIT_HANDOVER", "visit", visit.getId(), Map.of("from", from == null ? "none" : from,
                "to", body.waiterId(), "table", visit.getTableNumber(), "byAdmin", ShiftService.userId(admin)));
        Map<String, Object> payload = Map.of("kind", "visit", "id", visit.getId());
        events.publishEvent(new WsEvent("/topic/staff/" + body.waiterId(), payload));
        if (from != null) {
            events.publishEvent(new WsEvent("/topic/staff/" + from, payload));
        }
        VisitSummary summary = visitService.listHall(visit.getHallId()).stream().filter(v -> v.id().equals(visitId))
                .findFirst().orElseThrow();
        return new FloorTable(summary, name(target, target.getUserId()));
    }

    private static boolean overdue(OffsetDateTime since, Duration limit, OffsetDateTime now) {
        return since != null && !now.isBefore(since.plus(limit));
    }

    private static long minutes(OffsetDateTime since, OffsetDateTime now) {
        return since == null ? 0 : Math.max(0, Duration.between(since, now).toMinutes());
    }

    private static String name(StaffShift shift, Long id) {
        if (shift != null && shift.getUserName() != null && !shift.getUserName().isBlank()) {
            return shift.getUserName();
        }
        return id == null ? null : "№" + id;
    }
}
