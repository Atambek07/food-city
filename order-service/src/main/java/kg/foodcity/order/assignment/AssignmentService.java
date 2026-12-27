package kg.foodcity.order.assignment;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.Collectors;
import kg.foodcity.order.audit.AuditService;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.order.DbLock;
import kg.foodcity.order.shift.StaffShift;
import kg.foodcity.order.shift.StaffShiftRepository;
import kg.foodcity.order.visit.TableVisit;
import kg.foodcity.order.visit.VisitService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AssignmentService {
    private final AssignmentRepository assignments;
    private final StaffShiftRepository shifts;
    private final EntityManager em;
    private final AuditService audit;
    private final Clock clock;
    private final DbLock locks;

    public AssignmentService(AssignmentRepository assignments, StaffShiftRepository shifts, EntityManager em,
            AuditService audit, Clock clock, DbLock locks) {
        this.assignments = assignments;
        this.shifts = shifts;
        this.em = em;
        this.audit = audit;
        this.clock = clock;
        this.locks = locks;
    }

    public record Waiter(long shiftId, long userId, String userName, StaffShift.Status status, List<String> tables) {}

    @Transactional(readOnly = true)
    public List<Waiter> hall(long hallId) {
        var tables = assignments.inHall(hallId).stream().collect(Collectors.groupingBy(
                AssignmentRepository.Seat::shiftId, Collectors.mapping(AssignmentRepository.Seat::tableNumber,
                        Collectors.toList())));
        return shifts.findOpenWaitersInHall(hallId).stream().map(s -> new Waiter(s.getId(), s.getUserId(),
                s.getUserName(), s.getStatus(), tables.getOrDefault(s.getId(), List.of()))).toList();
    }

    @Transactional
    public void replace(long shiftId, List<String> tables, long admin) {
        if (tables == null || tables.stream().anyMatch(t -> t == null || t.isBlank() || t.length() > 20)) {
            throw new BadRequestException("Передайте список номеров столов длиной от 1 до 20 символов");
        }
        StaffShift shift = em.find(StaffShift.class, shiftId, LockModeType.PESSIMISTIC_WRITE);
        if (shift == null || shift.getStatus() == StaffShift.Status.CLOSED || !"WAITER".equals(shift.getRole())
                || shift.getHallId() == null) {
            throw new ConflictException("Нужна открытая смена официанта с указанным залом");
        }
        long hall = shift.getHallId();
        long user = shift.getUserId();
        // Две замены в зале могут затронуть одни и те же столы разных смен.
        locks.lock("assignments:" + hall);
        var wanted = new TreeSet<String>();
        tables.forEach(t -> wanted.add(t.strip()));
        var added = new TreeSet<>(wanted);
        var previous = assignments.mine(user);
        added.removeAll(previous);
        // Как при пересадке, берём ключи столов в лексикографическом порядке до строк визитов.
        added.forEach(number -> locks.lock(VisitService.tableKey(hall, number)));
        OffsetDateTime now = OffsetDateTime.now(clock);
        for (String number : previous) {
            if (!wanted.contains(number)) {
                assignments.release(hall, number, now);
            }
        }
        for (String number : added) {
            assignments.release(hall, number, now);
            assignments.add(shiftId, user, hall, number, admin, now);
        }
        if (!added.isEmpty()) {
            var visits = em.createQuery("""
                    select v from TableVisit v where v.hallId = :hall and v.tableNumber in :numbers
                    and v.status <> kg.foodcity.order.visit.VisitStatus.CLOSED order by v.id
                    """, TableVisit.class).setParameter("hall", hall).setParameter("numbers", added)
                    .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
            for (TableVisit visit : visits) {
                // у гостевого визита (R7) официанта может не быть
                if (!Objects.equals(visit.getWaiterId(), user)) {
                    Long from = visit.getWaiterId();
                    visit.handOverTo(user);
                    audit.record("VISIT_HANDOVER", "visit", visit.getId(), Map.of("from", from == null ? "none" : from, "to", user,
                            "table", visit.getTableNumber(), "byAdmin", true));
                }
            }
        }
        audit.record("TABLE_ASSIGN", "shift", shiftId, Map.of("userId", user, "hallId", hall,
                "previous", previous, "tables", wanted));
    }
}
