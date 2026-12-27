package kg.foodcity.order.cashier;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Кассовая смена (ТЗ v1.0 §9, R4b): {@code OPEN → CLOSED} с расчётом и фактом наличных. */
@Entity
@Table(name = "cash_shift")
public class CashShift {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long cashierId;
    private String cashierName;
    private OffsetDateTime openedAt;
    private BigDecimal openingFloat;
    private OffsetDateTime closedAt;
    private BigDecimal expected;
    private BigDecimal counted;

    @Version
    private long version;

    protected CashShift() {
    }

    public CashShift(Long cashierId, String cashierName, BigDecimal openingFloat, OffsetDateTime openedAt) {
        this.cashierName = cashierName;
        this.cashierId = cashierId;
        this.openingFloat = openingFloat;
        this.openedAt = openedAt;
    }

    public void close(BigDecimal expected, BigDecimal counted, OffsetDateTime at) {
        this.expected = expected;
        this.counted = counted;
        this.closedAt = at;
    }

    public Long getId() {
        return id;
    }

    public Long getCashierId() {
        return cashierId;
    }

    public String getCashierName() {
        return cashierName;
    }

    public OffsetDateTime getOpenedAt() {
        return openedAt;
    }

    public BigDecimal getOpeningFloat() {
        return openingFloat;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }

    public BigDecimal getExpected() {
        return expected;
    }

    public BigDecimal getCounted() {
        return counted;
    }
}
