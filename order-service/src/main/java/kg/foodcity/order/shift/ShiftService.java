package kg.foodcity.order.shift;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import kg.foodcity.order.assignment.AssignmentRepository;
import kg.foodcity.order.audit.AuditService;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.ForbiddenException;
import kg.foodcity.order.common.ws.WsEvent;
import kg.foodcity.order.visit.TableVisitRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Смены и перерывы (ТЗ v1.0 §6.4, §9.6). Одна незакрытая смена на сотрудника (V19). Закончить смену нельзя, пока
 * сотрудник отвечает за незакрытые столы: стол не должен остаться без официанта (передача столов — этап R5).
 */
@Service
public class ShiftService {

    private static final ZoneId BISHKEK = ZoneId.of("Asia/Bishkek");

    private final StaffShiftRepository shifts;
    private final ShiftBreakRepository breaks;
    private final TableVisitRepository visits;
    private final AuditService audit;
    private final Clock clock;
    private final AssignmentRepository assignments;
    private final ApplicationEventPublisher events;

    public ShiftService(StaffShiftRepository shifts, ShiftBreakRepository breaks, TableVisitRepository visits,
            AuditService audit, Clock clock, AssignmentRepository assignments, ApplicationEventPublisher events) {
        this.events = events;
        this.shifts = shifts;
        this.breaks = breaks;
        this.visits = visits;
        this.audit = audit;
        this.clock = clock;
        this.assignments = assignments;
    }

    /** Смена в ответе: отработано = длительность минус перерывы (до текущего момента, если смена идёт). */
    public record ShiftView(Long id, Long userId, String role, Long hallId, StaffShift.Status status,
            OffsetDateTime startedAt, OffsetDateTime endedAt, OffsetDateTime breakStartedAt, long workedMinutes,
            long breakMinutes) {
    }

    public record MyShifts(ShiftView current, List<ShiftView> history) {
    }

    @Transactional(readOnly = true)
    public MyShifts mine(Jwt user) {
        List<StaffShift> list = shifts.findTop30ByUserIdOrderByStartedAtDesc(userId(user));
        List<ShiftView> views = views(list);
        ShiftView current = views.stream().filter(v -> v.status() != StaffShift.Status.CLOSED).findFirst().orElse(null);
        return new MyShifts(current, views);
    }

    @Transactional
    public ShiftView start(Jwt user) {
        Long userId = userId(user);
        if (shifts.findOpenForUpdate(userId).isPresent()) {
            throw new ConflictException("Смена уже начата");
        }
        Number hall = user.getClaim("hallId");
        StaffShift shift = new StaffShift(userId, user.getClaimAsString("role"), hall == null ? null : hall.longValue(),
                user.getClaimAsString("name"), now());
        try {
            shifts.saveAndFlush(shift);
        } catch (DataIntegrityViolationException e) {
            // гонка двух «Начать смену»: второй упирается в UNIQUE staff_shift_open_uk
            throw new ConflictException("Смена уже начата");
        }
        audit.record("SHIFT_START", "shift", shift.getId(), Map.of());
        return view(shift);
    }

    @Transactional
    public ShiftView startBreak(Jwt user, Long substituteUserId) {
        StaffShift shift = open(user);
        if (shift.getStatus() != StaffShift.Status.ON_SHIFT) {
            throw new ConflictException("Перерыв уже идёт");
        }
        if (substituteUserId != null) {
            boolean eligible = "WAITER".equals(shift.getRole()) && shift.getHallId() != null
                    && !substituteUserId.equals(shift.getUserId()) && shifts.findOpen(substituteUserId)
                    .filter(s -> "WAITER".equals(s.getRole()) && shift.getHallId().equals(s.getHallId())
                            && s.getStatus() == StaffShift.Status.ON_SHIFT).isPresent();
            if (!eligible) {
                throw new ConflictException("Выберите другого официанта своего зала на смене");
            }
        }
        shift.setStatus(StaffShift.Status.ON_BREAK);
        notifyCover(breaks.save(new ShiftBreak(shift.getId(), now(), substituteUserId)));
        audit.record("SHIFT_BREAK_START", "shift", shift.getId(), Map.of());
        return view(shift);
    }

    @Transactional
    public ShiftView endBreak(Jwt user) {
        StaffShift shift = open(user);
        if (shift.getStatus() != StaffShift.Status.ON_BREAK) {
            throw new ConflictException("Перерыв не начат");
        }
        finishBreak(shift, now());
        shift.setStatus(StaffShift.Status.ON_SHIFT);
        audit.record("SHIFT_BREAK_END", "shift", shift.getId(), Map.of());
        return view(shift);
    }

    @Transactional
    public ShiftView end(Jwt user) {
        StaffShift shift = open(user);
        long openTables = visits.countOpenByWaiter(shift.getUserId());
        if (openTables > 0) {
            throw new ConflictException("У вас незакрытые столы (" + openTables + "): закройте или передайте их");
        }
        OffsetDateTime now = now();
        finishBreak(shift, now);
        shift.close(now);
        assignments.close(shift.getId(), now);
        audit.record("SHIFT_END", "shift", shift.getId(), Map.of());
        return view(shift);
    }

    /** Официант на смене (не на перерыве) — иначе 409: стол открывает и ведёт только работающий официант. */
    @Transactional(readOnly = true)
    public void requireOnShift(Long userId) {
        StaffShift shift = shifts.findOpen(userId).orElseThrow(() -> new ConflictException("Сначала начните смену"));
        if (shift.getStatus() != StaffShift.Status.ON_SHIFT) {
            throw new ConflictException("Вы на перерыве: закончите перерыв");
        }
    }

    /** Смены за день по Бишкеку (для руководства). */
    @Transactional(readOnly = true)
    public List<ShiftView> forDate(LocalDate date) {
        if (date == null) {
            throw new BadRequestException("Укажите date");
        }
        OffsetDateTime from = date.atStartOfDay(BISHKEK).toOffsetDateTime();
        return views(shifts.findByStartedAtGreaterThanEqualAndStartedAtLessThanOrderByStartedAtDesc(from,
                from.plusDays(1)));
    }

    /** R7: кто подменяет официанта на перерыве (если он на перерыве и назвал подменяющего). */
    public Optional<Long> substituteFor(Long waiterId) {
        return shifts.findOpen(waiterId).filter(s -> s.getStatus() == StaffShift.Status.ON_BREAK)
                .flatMap(s -> breaks.findByShiftIdAndEndedAtIsNull(s.getId())).map(ShiftBreak::getSubstituteUserId);
    }

    public Map<Long, String> coveredWaiters(Long me) {
        return shifts.findCoveredBy(me).stream().collect(Collectors.toMap(StaffShift::getUserId,
                s -> s.getUserName() == null || s.getUserName().isBlank() ? "№" + s.getUserId() : s.getUserName()));
    }

    private void finishBreak(StaffShift shift, OffsetDateTime at) {
        breaks.findByShiftIdAndEndedAtIsNull(shift.getId()).ifPresent(b -> {
            b.end(at);
            notifyCover(b);
        });
    }

    private void notifyCover(ShiftBreak pause) {
        if (pause.getSubstituteUserId() != null) {
            events.publishEvent(new WsEvent("/topic/staff/" + pause.getSubstituteUserId(),
                    Map.of("kind", "cover", "id", pause.getId())));
        }
    }

    private StaffShift open(Jwt user) {
        return shifts.findOpenForUpdate(userId(user)).orElseThrow(() -> new ConflictException("Смена не начата"));
    }

    private ShiftView view(StaffShift shift) {
        return views(List.of(shift)).getFirst();
    }

    private List<ShiftView> views(List<StaffShift> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        Map<Long, List<ShiftBreak>> byShift = breaks.findByShiftIdIn(list.stream().map(StaffShift::getId).toList())
                .stream().collect(Collectors.groupingBy(ShiftBreak::getShiftId));
        OffsetDateTime now = now();
        return list.stream().map(s -> {
            List<ShiftBreak> own = byShift.getOrDefault(s.getId(), List.of());
            long breakMinutes = own.stream()
                    .mapToLong(b -> Duration.between(b.getStartedAt(), b.getEndedAt() != null ? b.getEndedAt() : now)
                            .toMinutes())
                    .sum();
            OffsetDateTime end = s.getEndedAt() != null ? s.getEndedAt() : now;
            long total = Duration.between(s.getStartedAt(), end).toMinutes();
            OffsetDateTime breakStarted = own.stream().filter(b -> b.getEndedAt() == null)
                    .map(ShiftBreak::getStartedAt).findFirst().orElse(null);
            return new ShiftView(s.getId(), s.getUserId(), s.getRole(), s.getHallId(), s.getStatus(), s.getStartedAt(),
                    s.getEndedAt(), breakStarted, Math.max(0, total - breakMinutes), breakMinutes);
        }).toList();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    /** id сотрудника из subject токена; нет входа → 403. */
    public static Long userId(Jwt user) {
        if (user == null) {
            throw new ForbiddenException("Нужен вход сотрудника");
        }
        try {
            return Long.valueOf(user.getSubject());
        } catch (NumberFormatException e) {
            throw new ForbiddenException("Нужен вход сотрудника");
        }
    }
}
