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

    List<StaffShift> findByStartedAtGreaterThanEqualAndStartedAtLessThanOrderByStartedAtDesc(OffsetDateTime from,
            OffsetDateTime to);
}
