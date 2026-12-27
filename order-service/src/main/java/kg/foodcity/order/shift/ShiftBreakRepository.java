package kg.foodcity.order.shift;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ShiftBreakRepository extends JpaRepository<ShiftBreak, Long> {

    Optional<ShiftBreak> findByShiftIdAndEndedAtIsNull(Long shiftId);

    List<ShiftBreak> findByShiftIdIn(Collection<Long> shiftIds);
}
