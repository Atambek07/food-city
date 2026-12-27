package kg.foodcity.order.shift;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

/** Перерыв внутри смены; открытый перерыв ({@code endedAt = null}) у смены не больше одного (V19). */
@Entity
@Table(name = "shift_break")
public class ShiftBreak {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long shiftId;

    @Column(nullable = false)
    private OffsetDateTime startedAt;

    private OffsetDateTime endedAt;

    protected ShiftBreak() {
    }

    public ShiftBreak(Long shiftId, OffsetDateTime startedAt) {
        this.shiftId = shiftId;
        this.startedAt = startedAt;
    }

    public Long getShiftId() {
        return shiftId;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public OffsetDateTime getEndedAt() {
        return endedAt;
    }

    public void end(OffsetDateTime at) {
        this.endedAt = at;
    }
}
