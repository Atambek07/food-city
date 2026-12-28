package kg.foodcity.order.staffrequest;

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

/** Запрос сотрудника (R5a, ТЗ v1.0 §6.5): передача стола, помощь, вызов администратора и т. п. */
@Entity
@Table(name = "staff_request")
public class StaffRequest {

    public enum Type { HANDOVER, HELP, CALL_ADMIN, EXTRA_STAFF, ORDER_PROBLEM, URGENT, TASK, GUEST_CALL, GUEST_BILL, GUEST_WISH;

        /** R7: обращение гостя по QR стола — без отправителя-сотрудника. */
        public boolean guest() {
            return this == GUEST_CALL || this == GUEST_BILL || this == GUEST_WISH;
        }
    }

    public enum Status { OPEN, ACCEPTED, DECLINED, EXPIRED, DONE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    private Type type;

    @Column(name = "from_user_id")
    private Long fromUserId;

    @Column(name = "from_name")
    private String fromName;

    @Column(name = "to_user_id")
    private Long toUserId;

    @Column(name = "to_name")
    private String toName;

    @Column(name = "hall_id")
    private Long hallId;

    @Column(name = "visit_id")
    private Long visitId;

    private String text;

    @Enumerated(EnumType.STRING)
    private Status status;

    @Column(name = "created_at")
    private OffsetDateTime createdAt;

    @Column(name = "resolved_at")
    private OffsetDateTime resolvedAt;

    @Column(name = "resolved_by")
    private Long resolvedBy;

    @Column(name = "due_at")
    private OffsetDateTime dueAt;

    @Version
    private long version;

    protected StaffRequest() {
    }

    public StaffRequest(Type type, Long fromUserId, String fromName, Long toUserId, String toName, Long hallId,
            Long visitId, String text, OffsetDateTime createdAt) {
        this.type = type;
        this.fromUserId = fromUserId;
        this.fromName = fromName;
        this.toUserId = toUserId;
        this.toName = toName;
        this.hallId = hallId;
        this.visitId = visitId;
        this.text = text;
        this.status = Status.OPEN;
        this.createdAt = createdAt;
    }

    /** R6: поручение администратора — к сроку. */
    public static StaffRequest task(Long adminId, String adminName, Long toUserId, String toName, Long hallId,
            Long visitId, String text, OffsetDateTime createdAt, OffsetDateTime dueAt) {
        StaffRequest r = new StaffRequest(Type.TASK, adminId, adminName, toUserId, toName, hallId, visitId, text, createdAt);
        r.dueAt = dueAt;
        return r;
    }

    public OffsetDateTime getDueAt() {
        return dueAt;
    }

    /** Открыт или принят в работу (поручение): ещё не закрыт. */
    public boolean live() {
        return status == Status.OPEN || (type == Type.TASK && status == Status.ACCEPTED);
    }

    /** Закрыть запрос: принят, отклонён, просрочен или выполнен. */
    public void resolve(Status target, Long by, OffsetDateTime at) {
        this.status = target;
        this.resolvedBy = by;
        this.resolvedAt = at;
    }

    public Long getId() {
        return id;
    }

    public Type getType() {
        return type;
    }

    public Long getFromUserId() {
        return fromUserId;
    }

    public String getFromName() {
        return fromName;
    }

    public Long getToUserId() {
        return toUserId;
    }

    public String getToName() {
        return toName;
    }

    public Long getHallId() {
        return hallId;
    }

    public Long getVisitId() {
        return visitId;
    }

    public String getText() {
        return text;
    }

    public Status getStatus() {
        return status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getResolvedAt() {
        return resolvedAt;
    }
}
