package kg.foodcity.order.order;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

/**
 * Журнал смен статуса заказа ({@code venueOrderId = null}) и подзаказов: кто и когда. Только добавление.
 * Ссылки хранятся числами, а не связями: журнал пишут и читают отдельно от заказа.
 */
@Entity
@Table(name = "status_history")
public class StatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long orderId;
    private Long venueOrderId;
    private String fromStatus;
    private String toStatus;
    private String changedBy;
    private OffsetDateTime changedAt;

    protected StatusHistory() {
    }

    public StatusHistory(Long orderId, Long venueOrderId, String fromStatus, String toStatus, String changedBy,
            OffsetDateTime changedAt) {
        this.orderId = orderId;
        this.venueOrderId = venueOrderId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.changedBy = changedBy;
        this.changedAt = changedAt;
    }

    public Long getVenueOrderId() {
        return venueOrderId;
    }

    public String getFromStatus() {
        return fromStatus;
    }

    public String getToStatus() {
        return toStatus;
    }

    public String getChangedBy() {
        return changedBy;
    }
}
