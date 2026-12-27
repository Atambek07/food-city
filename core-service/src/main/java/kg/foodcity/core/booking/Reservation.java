package kg.foodcity.core.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import kg.foodcity.core.common.error.ConflictException;
import org.hibernate.annotations.Formula;

/**
 * Бронь стола или зоны (ТЗ §6.6, §9). Колонку {@code period} (tstzrange для EXCLUDE) считает PostgreSQL из
 * {@code starts_at}/{@code ends_at} — в entity её нет. Статус меняется только через {@link #moveTo}.
 */
@Entity
@Table(name = "reservation")
public class Reservation {

    @Column(name = "buffer_minutes")
    private int bufferMinutes;

    @Formula("upper(period)")
    private OffsetDateTime busyUntil;

    void setBufferMinutes(int minutes) { bufferMinutes = minutes; }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_token", nullable = false, updatable = false, length = 32)
    private String publicToken;

    @Column(name = "hall_id", nullable = false)
    private Long hallId;

    @Column(name = "table_id")
    private Long tableId;

    @Column(name = "zone_id")
    private Long zoneId;

    @Column(name = "starts_at", nullable = false)
    private OffsetDateTime startsAt;

    @Column(name = "ends_at", nullable = false)
    private OffsetDateTime endsAt;

    @Column(nullable = false)
    private int guests;

    private String occasion;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String phone;

    private String comment;

    @Column(nullable = false)
    private String lang;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ReservationStatus status;

    @Column(name = "cancel_reason")
    private String cancelReason;

    @Column(name = "deposit_amount")
    private BigDecimal depositAmount;

    @Column(name = "deposit_payment_id")
    private Long depositPaymentId;

    @Column(name = "deposit_paid_at")
    private OffsetDateTime depositPaidAt;

    @Column(name = "deposit_refunded_at")
    private OffsetDateTime depositRefundedAt;

    @Column(name = "preorder_order_id")
    private Long preorderOrderId;

    @Column(name = "preorder_order_token")
    private String preorderOrderToken;

    @Column(name = "consent_at", nullable = false)
    private OffsetDateTime consentAt;

    @Column(name = "reminded_at")
    private OffsetDateTime remindedAt;

    @Column(name = "pending_since")
    private OffsetDateTime pendingSince;

    @Enumerated(EnumType.STRING)
    @Column(name = "deposit_action")
    private DepositAction depositAction;

    @Column(name = "deposit_action_attempts", nullable = false)
    private int depositActionAttempts;

    @Column(name = "deposit_action_failed_at")
    private OffsetDateTime depositActionFailedAt;

    /** Предзаказ отменённой брони ещё не отменён в order. */
    @Column(name = "preorder_cancel_pending", nullable = false)
    private boolean preorderCancelPending;

    @Column(name = "preorder_cancel_attempts", nullable = false)
    private int preorderCancelAttempts;

    @Column(name = "preorder_cancel_failed_at")
    private OffsetDateTime preorderCancelFailedAt;

    /** Что сделать с депозитом в order после коммита (повторяет планировщик). */
    public enum DepositAction {
        /** Вернуть оплаченный депозит гостю. */
        REFUND,
        /** Закрыть неоплаченный платёж депозита (бронь отменили до оплаты). */
        VOID
    }

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /** Кассир и планировщик меняют статус одновременно: второй получит 409 (GlobalExceptionHandler). */
    @Version
    private long version;

    /** Переход по state machine {@link ReservationStatus}; запрещённый → 409. */
    public void moveTo(ReservationStatus next, OffsetDateTime now) {
        if (!status.canMoveTo(next)) {
            throw new ConflictException("Бронь в статусе " + status + ", перевести в " + next + " нельзя");
        }
        status = next;
        if (next == ReservationStatus.PENDING) {
            pendingSince = now;
        }
    }

    /** Депозит оплачен и ещё не возвращён. */
    public boolean isDepositHeld() {
        return depositPaidAt != null && depositRefundedAt == null;
    }

    public Long getId() {
        return id;
    }

    public String getPublicToken() {
        return publicToken;
    }

    public void setPublicToken(String publicToken) {
        this.publicToken = publicToken;
    }

    public Long getHallId() {
        return hallId;
    }

    public void setHallId(Long hallId) {
        this.hallId = hallId;
    }

    public Long getTableId() {
        return tableId;
    }

    public void setTableId(Long tableId) {
        this.tableId = tableId;
    }

    public Long getZoneId() {
        return zoneId;
    }

    public void setZoneId(Long zoneId) {
        this.zoneId = zoneId;
    }

    public OffsetDateTime getStartsAt() {
        return startsAt;
    }

    public void setStartsAt(OffsetDateTime startsAt) {
        this.startsAt = startsAt;
    }

    public OffsetDateTime getEndsAt() {
        return endsAt;
    }

    public void setEndsAt(OffsetDateTime endsAt) {
        this.endsAt = endsAt;
    }

    public int getGuests() {
        return guests;
    }

    public void setGuests(int guests) {
        this.guests = guests;
    }

    public String getOccasion() {
        return occasion;
    }

    public void setOccasion(String occasion) {
        this.occasion = occasion;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public void setCustomerId(Long customerId) {
        this.customerId = customerId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public String getLang() {
        return lang;
    }

    public void setLang(String lang) {
        this.lang = lang;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    /** Начальный статус при создании; дальше — только {@link #moveTo}. */
    public void setInitialStatus(ReservationStatus status) {
        this.status = status;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }

    public BigDecimal getDepositAmount() {
        return depositAmount;
    }

    public void setDepositAmount(BigDecimal depositAmount) {
        this.depositAmount = depositAmount;
    }

    public Long getDepositPaymentId() {
        return depositPaymentId;
    }

    public void setDepositPaymentId(Long depositPaymentId) {
        this.depositPaymentId = depositPaymentId;
    }

    public OffsetDateTime getDepositPaidAt() {
        return depositPaidAt;
    }

    public void setDepositPaidAt(OffsetDateTime depositPaidAt) {
        this.depositPaidAt = depositPaidAt;
    }

    public OffsetDateTime getDepositRefundedAt() {
        return depositRefundedAt;
    }

    public void setDepositRefundedAt(OffsetDateTime depositRefundedAt) {
        this.depositRefundedAt = depositRefundedAt;
    }

    public Long getPreorderOrderId() {
        return preorderOrderId;
    }

    public void setPreorderOrderId(Long preorderOrderId) {
        this.preorderOrderId = preorderOrderId;
    }

    public String getPreorderOrderToken() {
        return preorderOrderToken;
    }

    public void setPreorderOrderToken(String preorderOrderToken) {
        this.preorderOrderToken = preorderOrderToken;
    }

    public OffsetDateTime getConsentAt() {
        return consentAt;
    }

    public void setConsentAt(OffsetDateTime consentAt) {
        this.consentAt = consentAt;
    }

    public OffsetDateTime getRemindedAt() {
        return remindedAt;
    }

    public void setRemindedAt(OffsetDateTime remindedAt) {
        this.remindedAt = remindedAt;
    }

    public OffsetDateTime getPendingSince() {
        return pendingSince;
    }

    public void setPendingSince(OffsetDateTime pendingSince) {
        this.pendingSince = pendingSince;
    }

    public DepositAction getDepositAction() {
        return depositAction;
    }

    public void setDepositAction(DepositAction depositAction) {
        this.depositAction = depositAction;
    }

    public int getDepositActionAttempts() {
        return depositActionAttempts;
    }

    public void setDepositActionAttempts(int depositActionAttempts) {
        this.depositActionAttempts = depositActionAttempts;
    }

    public OffsetDateTime getDepositActionFailedAt() {
        return depositActionFailedAt;
    }

    public void setDepositActionFailedAt(OffsetDateTime depositActionFailedAt) {
        this.depositActionFailedAt = depositActionFailedAt;
    }

    public boolean isPreorderCancelPending() {
        return preorderCancelPending;
    }

    public void setPreorderCancelPending(boolean preorderCancelPending) {
        this.preorderCancelPending = preorderCancelPending;
    }

    public int getPreorderCancelAttempts() {
        return preorderCancelAttempts;
    }

    public OffsetDateTime getPreorderCancelFailedAt() {
        return preorderCancelFailedAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public long getVersion() {
        return version;
    }
}
