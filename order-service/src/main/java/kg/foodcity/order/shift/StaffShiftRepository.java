package kg.foodcity.order.shift;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface StaffShiftRepository extends JpaRepository<StaffShift, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from StaffShift s where s.userId = :userId and s.status <> kg.foodcity.order.shift.StaffShift.Status.CLOSED")
    Optional<StaffShift> findOpenForUpdate(Long userId);

    @Query("select s from StaffShift s where s.userId = :userId and s.status <> kg.foodcity.order.shift.StaffShift.Status.CLOSED")
    Optional<StaffShift> findOpen(Long userId);

    List<StaffShift> findTop30ByUserIdOrderByStartedAtDesc(Long userId);

    /** Официанты зала на смене или перерыве (R5a): кому можно передать стол. */
    @Query("select s from StaffShift s where s.hallId = :hallId and s.role = 'WAITER'"
            + " and s.status <> kg.foodcity.order.shift.StaffShift.Status.CLOSED order by s.userName, s.userId")
    List<StaffShift> findOpenWaitersInHall(Long hallId);

    /** Кассиры и повара на смене — без зала, поэтому общие для всех этажей. */
    @Query("select s from StaffShift s where s.role in ('CASHIER', 'COOK')"
            + " and s.status <> kg.foodcity.order.shift.StaffShift.Status.CLOSED order by s.userName, s.userId")
    List<StaffShift> findOpenSupportStaff();

    @Query("select s from StaffShift s join ShiftBreak b on b.shiftId = s.id"
            + " where b.endedAt is null and b.substituteUserId = :userId")
    List<StaffShift> findCoveredBy(Long userId);

    List<StaffShift> findByStartedAtGreaterThanEqualAndStartedAtLessThanOrderByStartedAtDesc(OffsetDateTime from,
            OffsetDateTime to);
}
