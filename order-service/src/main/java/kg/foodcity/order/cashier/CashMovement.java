package kg.foodcity.order.cashier;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Внесение или изъятие наличных в кассовой смене, всегда с причиной (R4b). */
@Entity
@Table(name = "cash_movement")
public class CashMovement {

    public enum Type { IN, OUT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long shiftId;

    @Enumerated(EnumType.STRING)
    private Type type;

    private BigDecimal amount;
    private String reason;
    private OffsetDateTime createdAt;

    protected CashMovement() {
    }

    public CashMovement(Long shiftId, Type type, BigDecimal amount, String reason, OffsetDateTime createdAt) {
        this.shiftId = shiftId;
        this.type = type;
        this.amount = amount;
        this.reason = reason;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public Type getType() {
        return type;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getReason() {
        return reason;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
