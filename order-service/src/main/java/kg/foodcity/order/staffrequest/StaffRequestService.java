package kg.foodcity.order.staffrequest;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kg.foodcity.order.audit.AuditService;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.ForbiddenException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.security.HallScope;
import kg.foodcity.order.common.ws.WsEvent;
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
import kg.foodcity.order.shift.ShiftService;
import kg.foodcity.order.shift.StaffShift;
import kg.foodcity.order.shift.StaffShiftRepository;
import kg.foodcity.order.staffrequest.StaffRequest.Status;
import kg.foodcity.order.staffrequest.StaffRequest.Type;
import kg.foodcity.order.visit.TableVisit;
import kg.foodcity.order.visit.TableVisitRepository;
import kg.foodcity.order.visit.VisitStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Запросы сотрудников и передача стола (R5a, ТЗ v1.0 §6.5). Передача: запрос → принимающий подтверждает → ответственный
 * меняется в той же транзакции → журнал. Не подтвердили за {@code staff.handover.timeout} ⚠ — запрос просрочен, стол
 * остаётся у прежнего официанта: стол никогда не остаётся без ответственного.
 * <p>
 * Блокировки: создание — строка визита, затем вставка запроса; подтверждение — строка запроса, затем строка визита.
 * Оплата и действия со столом берут только строку визита, поэтому взаимной блокировки нет.
 */
@Service
public class StaffRequestService {

    private final StaffRequestRepository requests;
    private final TableVisitRepository visits;
    private final StaffShiftRepository shifts;
    private final ShiftService shiftService;
    private final SettingService settings;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public StaffRequestService(StaffRequestRepository requests, TableVisitRepository visits, StaffShiftRepository shifts,
            ShiftService shiftService, SettingService settings, AuditService audit, ApplicationEventPublisher events,
            Clock clock) {
        this.requests = requests;
        this.visits = visits;
        this.shifts = shifts;
        this.shiftService = shiftService;
        this.settings = settings;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    /** Состояния визита, в которых гость видит стол и может обратиться (не уборка и не закрыт). */
    public static final Set<VisitStatus> GUEST_VISIBLE = EnumSet.of(VisitStatus.OPEN,
            VisitStatus.SERVING, VisitStatus.BILL_REQUESTED, VisitStatus.PAID);

    public record CreateRequest(Type type, Long toUserId, Long visitId, String text) {
    }

    public record RequestView(Long id, Type type, Long fromUserId, String fromName, Long toUserId, String toName,
            Long visitId, String tableNumber, String text, Status status, OffsetDateTime createdAt,
            OffsetDateTime expiresAt, boolean mine, boolean forMe, OffsetDateTime dueAt) {
    }

    public record Colleague(Long userId, String name, StaffShift.Status status) {
    }

    /** R6: поручение администратора сотруднику на смене; срок по умолчанию — {@code staff.task.timeout} ⚠. */
    /** {@code hallId} — зал «Зала», откуда дано поручение: нужен для кассира и повара, у их смены зала нет. */
    public record AssignTask(Long toUserId, Long visitId, String text, Integer dueMinutes, Long hallId) {
    }

    @Transactional(readOnly = true)
    public List<RequestView> mine(Jwt user) {
        Long me = ShiftService.userId(user);
        // shortcut: «за сутки» вместо рабочего дня — запросы короткоживущие, для смены этого хватает
        return requests.findMine(me, hallOf(user), now().minusHours(24)).stream().map(r -> view(r, me)).toList();
    }

    /** Официанты моего зала на смене (кроме меня): кому можно передать стол. */
    @Transactional(readOnly = true)
    public List<Colleague> colleagues(Jwt user) {
        Long me = ShiftService.userId(user);
        Long hall = hallOf(user);
        if (hall == null) {
            return List.of();
        }
        return shifts.findOpenWaitersInHall(hall).stream().filter(s -> !s.getUserId().equals(me))
                .map(s -> new Colleague(s.getUserId(), nameOrId(s.getUserName(), s.getUserId()), s.getStatus())).toList();
    }

    @Transactional
    public RequestView create(CreateRequest body, Jwt user) {
        if (body.type() == null) {
            throw new BadRequestException("Укажите тип запроса");
        }
        String text = body.text() == null || body.text().isBlank() ? null : body.text().strip();
        if (text != null && text.length() > 500) {
            throw new BadRequestException("Текст длиннее 500 символов");
        }
        if (body.type().guest()) {
            throw new BadRequestException("Это обращение гостя");
        }
        if (body.type() == Type.HANDOVER && !"WAITER".equals(user.getClaimAsString("role"))) {
            throw new ForbiddenException("Передать стол может только официант");
        }
        Long me = ShiftService.userId(user);
        shiftService.requireOnShift(me);
        Long hall = hallOf(user);
        String toName = null;
        Long visitId = body.visitId();
        if (body.type() == Type.HANDOVER) {
            if (visitId == null || body.toUserId() == null) {
                throw new BadRequestException("Укажите стол и кому передать");
            }
            if (body.toUserId().equals(me)) {
                throw new BadRequestException("Стол уже ваш");
            }
            TableVisit visit = visits.findForUpdate(visitId).orElseThrow(() -> new NotFoundException("Стол не найден"));
            if (!me.equals(visit.getWaiterId())) {
                throw new ForbiddenException("Передать можно только свой стол");
            }
            if (visit.getStatus() == VisitStatus.CLOSED) {
                throw new ConflictException("Стол уже закрыт");
            }
            StaffShift target = shifts.findOpen(body.toUserId())
                    .filter(s -> "WAITER".equals(s.getRole()) && hall != null && hall.equals(s.getHallId()))
                    .orElseThrow(() -> new ConflictException("Этот официант не на смене в вашем зале"));
            toName = nameOrId(target.getUserName(), target.getUserId());
        } else if (body.toUserId() != null) {
            toName = shifts.findOpen(body.toUserId()).map(s -> nameOrId(s.getUserName(), s.getUserId()))
                    .orElseThrow(() -> new ConflictException("Этот сотрудник не на смене"));
        }
        StaffRequest request = new StaffRequest(body.type(), me, user.getClaimAsString("name"), body.toUserId(), toName,
                hall, visitId, text, now());
        try {
            requests.saveAndFlush(request);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("Этот стол уже ждёт подтверждения передачи");
        }
        audit.record("STAFF_REQUEST", "staff_request", request.getId(),
                Map.of("type", body.type().name(), "to", body.toUserId() == null ? "all" : body.toUserId()));
        notify(request);
        return view(request, me);
    }

    /** Принимающий подтверждает передачу: ответственный за стол меняется в этой же транзакции. */
    @Transactional
    public RequestView accept(Long id, Jwt user) {
        Long me = ShiftService.userId(user);
        StaffRequest request = lockOpen(id);
        if (request.getType() != Type.HANDOVER && request.getType() != Type.TASK) {
            throw new ConflictException("Это не передача стола: отметьте «Выполнено»");
        }
        if (!me.equals(request.getToUserId())) {
            throw new ForbiddenException("Запрос адресован другому сотруднику");
        }
        if (request.getType() == Type.TASK) {
            request.resolve(Status.ACCEPTED, me, now());
            notify(request);
            return view(request, me);
        }
        // статус EXPIRED ставит планировщик: запись здесь откатилась бы вместе с ответом 409
        if (expired(request)) {
            throw new ConflictException("Запрос просрочен: стол остался у прежнего официанта");
        }
        shiftService.requireOnShift(me);
        TableVisit visit = visits.findForUpdate(request.getVisitId()).orElseThrow(() -> new NotFoundException("Стол не найден"));
        if (!request.getFromUserId().equals(visit.getWaiterId()) || visit.getStatus() == VisitStatus.CLOSED) {
            throw new ConflictException("Стол уже передан или закрыт: отклоните запрос");
        }
        visit.handOverTo(me);
        request.resolve(Status.ACCEPTED, me, now());
        audit.record("VISIT_HANDOVER", "visit", visit.getId(),
                Map.of("from", request.getFromUserId(), "to", me, "table", visit.getTableNumber()));
        notify(request);
        return view(request, me);
    }

    /** Принимающий отказывается или отправитель отзывает: стол остаётся у прежнего. */
    @Transactional
    public RequestView decline(Long id, Jwt user) {
        Long me = ShiftService.userId(user);
        StaffRequest request = lockOpen(id);
        if (!me.equals(request.getToUserId()) && !me.equals(request.getFromUserId())) {
            throw new ForbiddenException("Запрос адресован другому сотруднику");
        }
        request.resolve(Status.DECLINED, me, now());
        notify(request);
        return view(request, me);
    }

    /** Помощь оказана, вопрос решён: отмечает адресат (или любой в зале, если запрос всем) или отправитель. */
    @Transactional
    public RequestView done(Long id, Jwt user) {
        Long me = ShiftService.userId(user);
        StaffRequest request = lockLive(id);
        if (request.getType() == Type.HANDOVER) {
            throw new ConflictException("Передачу стола подтверждают или отклоняют");
        }
        boolean addressee = request.getToUserId() == null
                ? request.getHallId() == null || request.getHallId().equals(hallOf(user))
                : me.equals(request.getToUserId());
        if (!addressee && !me.equals(request.getFromUserId())) {
            throw new ForbiddenException("Запрос адресован другому сотруднику");
        }
        request.resolve(Status.DONE, me, now());
        if (request.getType() == Type.TASK) {
            audit.record("TASK_DONE", "staff_request", request.getId(), Map.of("by", me));
        }
        notify(request);
        return view(request, me);
    }

    @Transactional
    public RequestView assignTask(AssignTask body, Jwt admin) {
        String text = body.text() == null ? "" : body.text().strip();
        if (text.isEmpty() || text.length() > 500) {
            throw new BadRequestException("Опишите поручение (до 500 символов)");
        }
        if (body.toUserId() == null) {
            throw new BadRequestException("Укажите сотрудника");
        }
        if (body.dueMinutes() != null && (body.dueMinutes() < 1 || body.dueMinutes() > 720)) {
            throw new BadRequestException("Срок — от 1 до 720 минут");
        }
        StaffShift target = shifts.findOpen(body.toUserId())
                .orElseThrow(() -> new ConflictException("Этот сотрудник не на смене"));
        Long hall = target.getHallId() != null ? target.getHallId() : body.hallId();
        if (body.visitId() != null) {
            TableVisit visit = visits.findById(body.visitId()).orElseThrow(() -> new NotFoundException("Стол не найден"));
            if (visit.getStatus() == VisitStatus.CLOSED) {
                throw new ConflictException("Стол уже закрыт");
            }
            if (target.getHallId() == null) {
                hall = visit.getHallId();
            }
        }
        HallScope.check(admin, hall);
        OffsetDateTime due = body.dueMinutes() == null ? now().plus(settings.getDuration(SettingKey.STAFF_TASK_TIMEOUT))
                : now().plusMinutes(body.dueMinutes());
        StaffRequest task = requests.saveAndFlush(StaffRequest.task(ShiftService.userId(admin), admin.getClaimAsString("name"),
                target.getUserId(), nameOrId(target.getUserName(), target.getUserId()), hall, body.visitId(),
                text, now(), due));
        audit.record("TASK_ASSIGNED", "staff_request", task.getId(), Map.of("to", target.getUserId()));
        notify(task);
        return view(task, ShiftService.userId(admin));
    }

    /** Администратор закрывает вызов или запрос ({@code DONE}) либо отменяет поручение ({@code DECLINED}); передачу — нет. */
    @Transactional
    public RequestView adminResolve(Long id, Status target, Jwt admin) {
        StaffRequest request = lockLive(id);
        HallScope.check(admin, request.getHallId());
        if (request.getType() == Type.HANDOVER) {
            throw new ConflictException("Передачу стола подтверждает официант");
        }
        if (target != Status.DONE && target != Status.DECLINED) {
            throw new BadRequestException("Можно только выполнить или отменить");
        }
        Long me = ShiftService.userId(admin);
        request.resolve(target, me, now());
        audit.record("STAFF_REQUEST_ADMIN", "staff_request", request.getId(), Map.of("status", target.name()));
        notify(request);
        return view(request, me);
    }

    /** «Зал»: запросы зала с начала суток — для предупреждений и списка поручений. */
    @Transactional(readOnly = true)
    public List<StaffRequest> forFloor(Long hallId) {
        return requests.findForFloor(hallId, now().minusHours(24));
    }

    public RequestView viewFor(StaffRequest request, Long me) {
        return view(request, me);
    }

    /**
     * R7: обращение гостя к визиту по QR. Вызов или счёт уже открыт — возвращается тот же запрос (повторное нажатие);
     * новое обращение того же типа — не раньше {@code guest.call.cooldown} ⚠ после прошлого. Адресат — официант стола,
     * на перерыве — его подменяющий, не на смене — все официанты зала.
     */
    @Transactional
    public StaffRequest guestRequest(Long visitId, Type type, String rawText) {
        if (type == null || !type.guest()) {
            throw new BadRequestException("Неизвестное обращение");
        }
        String text = type != Type.GUEST_WISH || rawText == null || rawText.isBlank() ? null : rawText.strip();
        if (type == Type.GUEST_WISH && (text == null || text.length() > 300)) {
            throw new BadRequestException("Напишите пожелание (до 300 символов)");
        }
        // строка визита сериализует нажатия гостей одного стола
        TableVisit visit = visits.findForUpdate(visitId).orElseThrow(() -> new NotFoundException("Посещение не найдено"));
        if (!GUEST_VISIBLE.contains(visit.getStatus())) {
            throw new ConflictException("Посещение завершено");
        }
        if (type == Type.GUEST_BILL && visit.getStatus() == VisitStatus.PAID) {
            throw new ConflictException("Счёт уже оплачен");
        }
        StaffRequest last = requests.findFirstByVisitIdAndTypeOrderByCreatedAtDesc(visitId, type).orElse(null);
        if (last != null && last.getStatus() == Status.OPEN && type != Type.GUEST_WISH) {
            return last;
        }
        if (last != null && now().isBefore(last.getCreatedAt().plus(settings.getDuration(SettingKey.GUEST_CALL_COOLDOWN)))) {
            throw new ConflictException("Только что отправили — повторить можно чуть позже");
        }
        Long to = shiftService.substituteFor(visit.getWaiterId()).orElse(visit.getWaiterId());
        StaffShift target = shifts.findOpen(to).orElse(null);
        StaffRequest request = new StaffRequest(type, null, "Гость", target == null ? null : to,
                target == null ? null : nameOrId(target.getUserName(), to), visit.getHallId(), visitId, text, now());
        requests.saveAndFlush(request);
        audit.record("GUEST_REQUEST", "staff_request", request.getId(), Map.of("type", type.name(), "visit", visitId));
        notify(request);
        return request;
    }

    /** R7: обращения гостя к визиту — для его экрана. */
    @Transactional(readOnly = true)
    public List<StaffRequest> guestRequests(Long visitId) {
        return requests.findGuestRequests(visitId);
    }

    /** Планировщик: передачи, которые не подтвердили вовремя, — просрочены. */
    @Transactional
    public void expire(Long id) {
        requests.findForUpdate(id).filter(r -> r.getStatus() == Status.OPEN && expired(r)).ifPresent(r -> {
            r.resolve(Status.EXPIRED, null, now());
            audit.record("HANDOVER_EXPIRED", "staff_request", r.getId(), Map.of("visit", r.getVisitId()));
            notify(r);
        });
    }

    List<Long> overdueHandovers() {
        return requests.findOverdueHandoverIds(now().minus(settings.getDuration(SettingKey.STAFF_HANDOVER_TIMEOUT)));
    }

    private StaffRequest lockOpen(Long id) {
        StaffRequest request = requests.findForUpdate(id).orElseThrow(() -> new NotFoundException("Запрос не найден"));
        if (request.getStatus() != Status.OPEN) {
            throw new ConflictException("Запрос уже закрыт");
        }
        return request;
    }

    private StaffRequest lockLive(Long id) {
        StaffRequest request = requests.findForUpdate(id).orElseThrow(() -> new NotFoundException("Запрос не найден"));
        if (!request.live()) {
            throw new ConflictException("Запрос уже закрыт");
        }
        return request;
    }

    private boolean expired(StaffRequest request) {
        return request.getType() == Type.HANDOVER && !now().isBefore(expiresAt(request));
    }

    private OffsetDateTime expiresAt(StaffRequest request) {
        return request.getCreatedAt().plus(settings.getDuration(SettingKey.STAFF_HANDOVER_TIMEOUT));
    }

    /** В топик — только id: текст запроса клиент берёт по API со своими правами. */
    private void notify(StaffRequest request) {
        Map<String, Object> payload = Map.of("id", request.getId(), "status", request.getStatus().name());
        if (request.getToUserId() != null) {
            events.publishEvent(new WsEvent("/topic/staff/" + request.getToUserId(), payload));
        } else if (request.getHallId() != null) {
            events.publishEvent(new WsEvent("/topic/staff-hall/" + request.getHallId(), payload));
        }
        if (request.getFromUserId() != null) {
            events.publishEvent(new WsEvent("/topic/staff/" + request.getFromUserId(), payload));
        }
        // R6: «Зал» администратора узнаёт о вызовах сразу, остальное — опросом
        if (request.getType() == Type.CALL_ADMIN || request.getType() == Type.URGENT || request.getType() == Type.TASK
                || request.getType().guest()) {
            events.publishEvent(new WsEvent("/topic/admin", payload));
        }
    }

    private RequestView view(StaffRequest r, Long me) {
        String table = r.getVisitId() == null ? null : visits.findById(r.getVisitId()).map(TableVisit::getTableNumber).orElse(null);
        return new RequestView(r.getId(), r.getType(), r.getFromUserId(), nameOrId(r.getFromName(), r.getFromUserId()),
                r.getToUserId(), r.getToName(), r.getVisitId(), table, r.getText(), r.getStatus(), r.getCreatedAt(),
                r.getType() == Type.HANDOVER ? expiresAt(r) : null, me.equals(r.getFromUserId()),
                r.getToUserId() == null ? !me.equals(r.getFromUserId()) : me.equals(r.getToUserId()), r.getDueAt());
    }

    private static String nameOrId(String name, Long id) {
        return name == null || name.isBlank() ? "№" + id : name;
    }

    private static Long hallOf(Jwt user) {
        Number hall = user.getClaim("hallId");
        return hall == null ? null : hall.longValue();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
