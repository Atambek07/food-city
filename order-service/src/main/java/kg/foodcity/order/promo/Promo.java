package kg.foodcity.order.promo;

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
import java.math.RoundingMode;
import java.time.OffsetDateTime;

/** Промокод (ТЗ §6.8, §9). {@code used_count} меняют только атомарные UPDATE в {@link PromoRepository}. */
@Entity
@Table(name = "promo")
public class Promo {

    public enum Type { PERCENT, FIXED }

    /** ALL — весь фуд-холл, VENUE — подзаказ одной точки, DELIVERY — только стоимость доставки. */
    public enum Scope { ALL, VENUE, DELIVERY }

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String code;

    @Enumerated(EnumType.STRING)
    private Type type;

    private BigDecimal value;
    private BigDecimal minTotal;
    private OffsetDateTime startsAt;
    private OffsetDateTime endsAt;
    private Integer usageLimit;

    // правка админом не должна затирать счётчик, увеличенный заказом параллельно
    @Column(insertable = false, updatable = false)
    private int usedCount;

    private Integer perPhoneLimit;

    @Enumerated(EnumType.STRING)
    private Scope scope;

    private Long venueId;
    private boolean active;

    @Version
    private long version;

    /**
     * Скидка на сумму {@code base} (подытог, подзаказ точки или доставка — по scope): процент с округлением HALF_UP
     * до тыйына (ТЗ §15), фиксированная — не больше самой суммы.
     */
    public BigDecimal discountFor(BigDecimal base) {
        BigDecimal discount = type == Type.PERCENT
                ? base.multiply(value).divide(HUNDRED, 2, RoundingMode.HALF_UP)
                : value;
        return discount.min(base).setScale(2, RoundingMode.HALF_UP);
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public Type getType() {
        return type;
    }

    public BigDecimal getValue() {
        return value;
    }

    public BigDecimal getMinTotal() {
        return minTotal;
    }

    public OffsetDateTime getStartsAt() {
        return startsAt;
    }

    public OffsetDateTime getEndsAt() {
        return endsAt;
    }

    public Integer getUsageLimit() {
        return usageLimit;
    }

    public int getUsedCount() {
        return usedCount;
    }

    public Integer getPerPhoneLimit() {
        return perPhoneLimit;
    }

    public Scope getScope() {
        return scope;
    }

    public Long getVenueId() {
        return venueId;
    }

    public boolean isActive() {
        return active;
    }

    public long getVersion() {
        return version;
    }

    /** Все поля из запроса админа сразу (счётчик использований не трогается). */
    void apply(String code, Type type, BigDecimal value, BigDecimal minTotal, OffsetDateTime startsAt,
            OffsetDateTime endsAt, Integer usageLimit, Integer perPhoneLimit, Scope scope, Long venueId,
            boolean active) {
        this.code = code;
        this.type = type;
        this.value = value;
        this.minTotal = minTotal;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.usageLimit = usageLimit;
        this.perPhoneLimit = perPhoneLimit;
        this.scope = scope;
        this.venueId = venueId;
        this.active = active;
    }
}
