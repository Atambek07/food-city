package kg.foodcity.order.order;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Подзаказ одной точки: свой статус и ETA (ТЗ §6.4). Название точки — снимок KG/RU (ADR 0005).
 * Статус меняет только {@link OrderStatusService} по правилам {@link VenueOrderStatus}.
 */
@Entity
@Table(name = "venue_order")
public class VenueOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Order order;

    private Long venueId;
    private String venueNameKg;
    private String venueNameRu;

    @Enumerated(EnumType.STRING)
    private VenueOrderStatus status;

    private int prepMinutes;
    private Integer etaMinutes;
    /** Причина последней задержки (R3, V20): только для персонала, гостю не отдаётся. */
    private String etaReason;
    private OffsetDateTime delayedAt;
    private OffsetDateTime acceptedAt;
    private OffsetDateTime readyAt;
    private OffsetDateTime handedAt;
    private BigDecimal subtotal;
    private String cancelReason;
    /** Курс подачи (R3b, V22): 0 — сразу, 1–3 — ждёт «Подать курс» в статусе HELD. */
    private boolean rush;

    private int course;

    @Version
    private long version;

    @OneToMany(mappedBy = "venueOrder", cascade = CascadeType.ALL)
    @OrderBy("id")
    private List<OrderItem> items = new ArrayList<>();

    protected VenueOrder() {
    }

    public VenueOrder(Long venueId, String venueNameKg, String venueNameRu, VenueOrderStatus status,
            int prepMinutes) {
        this.venueId = venueId;
        this.venueNameKg = venueNameKg;
        this.venueNameRu = venueNameRu;
        this.status = status;
        this.prepMinutes = prepMinutes;
        this.subtotal = BigDecimal.ZERO.setScale(2);
    }

    public boolean isRush() {
        return rush;
    }

    void setRush(boolean rush) {
        this.rush = rush;
    }

    public int getCourse() {
        return course;
    }

    public void setCourse(int course) {
        this.course = course;
    }

    /** Добавляет позицию и прибавляет её сумму к сумме подзаказа. */
    public void addItem(OrderItem item) {
        item.setVenueOrder(this);
        items.add(item);
        subtotal = subtotal.add(item.getLineTotal());
    }

    void setOrder(Order order) {
        this.order = order;
    }

    public Long getId() {
        return id;
    }

    public Order getOrder() {
        return order;
    }

    public Long getVenueId() {
        return venueId;
    }

    public String getVenueNameKg() {
        return venueNameKg;
    }

    public String getVenueNameRu() {
        return venueNameRu;
    }

    public VenueOrderStatus getStatus() {
        return status;
    }

    void setStatus(VenueOrderStatus status) {
        this.status = status;
    }

    public int getPrepMinutes() {
        return prepMinutes;
    }

    public Integer getEtaMinutes() {
        return etaMinutes;
    }

    void setEtaMinutes(Integer etaMinutes) {
        this.etaMinutes = etaMinutes;
    }

    public String getEtaReason() {
        return etaReason;
    }

    public OffsetDateTime getDelayedAt() {
        return delayedAt;
    }

    void delay(int addMinutes, String reason, OffsetDateTime at) {
        this.etaMinutes = (etaMinutes == null ? 0 : etaMinutes) + addMinutes;
        this.etaReason = reason;
        this.delayedAt = at;
    }

    public OffsetDateTime getAcceptedAt() {
        return acceptedAt;
    }

    void setAcceptedAt(OffsetDateTime acceptedAt) {
        this.acceptedAt = acceptedAt;
    }

    public OffsetDateTime getReadyAt() {
        return readyAt;
    }

    void setReadyAt(OffsetDateTime readyAt) {
        this.readyAt = readyAt;
    }

    public OffsetDateTime getHandedAt() {
        return handedAt;
    }

    void setHandedAt(OffsetDateTime handedAt) {
        this.handedAt = handedAt;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }

    public long getVersion() {
        return version;
    }

    public List<OrderItem> getItems() {
        return items;
    }
}
