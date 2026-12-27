package kg.foodcity.order.shift;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;

/** Рабочая смена сотрудника (ТЗ v1.0 §6.4, §9.6): {@code ON_SHIFT ⇄ ON_BREAK → CLOSED}. */
@Entity
@Table(name = "staff_shift")
public class StaffShift {

    public enum Status { ON_SHIFT, ON_BREAK, CLOSED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false)
    private String role;

    private Long hallId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(nullable = false)
    private OffsetDateTime startedAt;

    private OffsetDateTime endedAt;

    @Column(name = "user_name")
    private String userName;

    @Version
    private long version;

    protected StaffShift() {
    }

    public StaffShift(Long userId, String role, Long hallId, OffsetDateTime startedAt) {
        this(userId, role, hallId, null, startedAt);
    }

    public StaffShift(Long userId, String role, Long hallId, String userName, OffsetDateTime startedAt) {
        this.userName = userName;
        this.userId = userId;
        this.role = role;
        this.hallId = hallId;
        this.status = Status.ON_SHIFT;
        this.startedAt = startedAt;
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public String getRole() {
        return role;
    }

    public Long getHallId() {
        return hallId;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public OffsetDateTime getEndedAt() {
        return endedAt;
    }

    public void close(OffsetDateTime at) {
        this.status = Status.CLOSED;
        this.endedAt = at;
    }

    public String getUserName() {
        return userName;
    }
}
