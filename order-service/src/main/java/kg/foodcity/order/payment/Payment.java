package kg.foodcity.order.payment;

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

/**
 * Платёж магазина (ТЗ §6.7, §9): за заказ ({@code orderId}) или депозит брони ({@code reservationId}).
 * Заказ хранится id, без связи JPA: платёж не тянет заказ в память, а заказ читается только под блокировкой
 * (OrderStatusService). Статусы (ТЗ §10): {@code PENDING → PAID → REFUNDED}, {@code PENDING → FAILED | EXPIRED}.
 */
@Entity
@Table(name = "payment")
public class Payment {

    public enum Provider { CASH, TRAINING_BANK }

    public enum Status { PENDING, PAID, FAILED, EXPIRED, REFUNDED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long orderId;
    private Long reservationId;

    @Enumerated(EnumType.STRING)
    private Provider provider;

    private BigDecimal amount;
    private BigDecimal refundedAmount = BigDecimal.ZERO.setScale(2);

    @Enumerated(EnumType.STRING)
    private Status status;

    private String providerRef;
    private OffsetDateTime createdAt;
    private OffsetDateTime paidAt;

    // callback банка и отмена заказа могут прийти одновременно (решение №20)
    @Version
    private long version;

    protected Payment() {
    }

    public Payment(Long orderId, Long reservationId, Provider provider, BigDecimal amount, OffsetDateTime createdAt) {
        this.orderId = orderId;
        this.reservationId = reservationId;
        this.provider = provider;
        this.amount = amount;
        this.status = Status.PENDING;
        this.createdAt = createdAt;
    }

    /** Сколько ещё можно вернуть. */
    public BigDecimal refundable() {
        return amount.subtract(refundedAmount);
    }

    void addRefund(BigDecimal refund) {
        refundedAmount = refundedAmount.add(refund);
    }

    public Long getId() {
        return id;
    }

    public Long getOrderId() {
        return orderId;
    }

    public Long getReservationId() {
        return reservationId;
    }

    public Provider getProvider() {
        return provider;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getRefundedAmount() {
        return refundedAmount;
    }

    public Status getStatus() {
        return status;
    }

    void setStatus(Status status) {
        this.status = status;
    }

    public String getProviderRef() {
        return providerRef;
    }

    void setProviderRef(String providerRef) {
        this.providerRef = providerRef;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getPaidAt() {
        return paidAt;
    }

    void setPaidAt(OffsetDateTime paidAt) {
        this.paidAt = paidAt;
    }
}
