package kg.foodcity.order.bank;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Платёж в «базе» учебного банка ({@code bank_payment}, ТЗ §9). Магазин для банка — просто merchant с callback URL. */
@Entity
@Table(name = "bank_payment")
public class BankPayment {

    public enum Status { PENDING, PAID, FAILED, REFUNDED }

    @Id
    private String id;

    private String merchantRef;
    private BigDecimal amount;
    private BigDecimal refundedAmount = BigDecimal.ZERO.setScale(2);

    @Enumerated(EnumType.STRING)
    private Status status;

    private String callbackUrl;
    private OffsetDateTime callbackSentAt;
    private int callbackAttempts;
    private OffsetDateTime createdAt;

    @Version
    private long version;

    protected BankPayment() {
    }

    BankPayment(String id, String merchantRef, BigDecimal amount, String callbackUrl, OffsetDateTime createdAt) {
        this.id = id;
        this.merchantRef = merchantRef;
        this.amount = amount;
        this.callbackUrl = callbackUrl;
        this.createdAt = createdAt;
        this.status = Status.PENDING;
    }

    public String getId() {
        return id;
    }

    public String getMerchantRef() {
        return merchantRef;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getRefundedAmount() {
        return refundedAmount;
    }

    void addRefund(BigDecimal refund) {
        refundedAmount = refundedAmount.add(refund);
    }

    public Status getStatus() {
        return status;
    }

    void setStatus(Status status) {
        this.status = status;
    }

    public String getCallbackUrl() {
        return callbackUrl;
    }

    void setCallbackSentAt(OffsetDateTime callbackSentAt) {
        this.callbackSentAt = callbackSentAt;
    }

    /** Ещё одна неудачная попытка доставить callback; возвращает их число. */
    int failCallback() {
        return ++callbackAttempts;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
