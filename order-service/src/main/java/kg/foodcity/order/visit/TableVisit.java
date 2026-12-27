package kg.foodcity.order.visit;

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
import kg.foodcity.order.common.error.ConflictException;

/**
 * Обслуживание стола (ТЗ v1.0 §6.3): стол, гости, ответственный официант. Все заказы зала по этому столу привязаны
 * к визиту ({@code orders.visit_id}); стол свободен, только когда визит {@code CLOSED}.
 */
@Entity
@Table(name = "table_visit")
public class TableVisit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 32)
    private String publicToken;

    @Column(nullable = false)
    private Long hallId;

    @Column(nullable = false)
    private String tableNumber;

    /** Сколько гостей; null — не указали (стол открыт сразу заказом официанта). */
    private Integer guests;

    @Column(nullable = false)
    private Long waiterId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private VisitStatus status;

    @Column(nullable = false)
    private OffsetDateTime openedAt;

    private OffsetDateTime billRequestedAt;
    private OffsetDateTime paidAt;
    private OffsetDateTime closedAt;

    @Version
    private long version;

    protected TableVisit() {
    }

    public TableVisit(String publicToken, Long hallId, String tableNumber, Integer guests, Long waiterId,
            OffsetDateTime openedAt) {
        this.publicToken = publicToken;
        this.hallId = hallId;
        this.tableNumber = tableNumber;
        this.guests = guests;
        this.waiterId = waiterId;
        this.status = VisitStatus.OPEN;
        this.openedAt = openedAt;
    }

    /** Переход по {@link VisitStatus#canMoveTo}; запрещённый → 409. */
    public void moveTo(VisitStatus target, OffsetDateTime at) {
        if (!status.canMoveTo(target)) {
            throw new ConflictException("Нельзя перевести стол из «" + status + "» в «" + target + "»");
        }
        switch (target) {
            case BILL_REQUESTED -> billRequestedAt = at;
            case PAID -> paidAt = at;
            case CLOSED -> closedAt = at;
            case SERVING -> {
                // дозаказ после запроса счёта или оплаты: счёт снова открыт
                billRequestedAt = null;
                paidAt = null;
            }
            default -> {
            }
        }
        status = target;
    }

    /** Перенос на другой стол (R2): номер меняется, визит и его заказы остаются. */
    public void moveToTable(Long hallId, String tableNumber) {
        this.hallId = hallId;
        this.tableNumber = tableNumber;
    }

    /** Объединение (R2): стол влит в другой визит и закрывается сразу, минуя уборку — гости пересели к соседям. */
    public void closeMerged(OffsetDateTime at) {
        this.status = VisitStatus.CLOSED;
        this.closedAt = at;
    }

    /** Гости объединённых столов складываются; неизвестно у одного — неизвестно у всех. */
    public void addGuests(Integer more) {
        this.guests = guests == null || more == null ? null : Math.min(100, guests + more);
    }

    /** Передача стола (R5a): ответственный меняется, визит и заказы остаются. */
    public void handOverTo(Long waiterId) {
        this.waiterId = waiterId;
    }

    public Long getId() {
        return id;
    }

    public String getPublicToken() {
        return publicToken;
    }

    public Long getHallId() {
        return hallId;
    }

    public String getTableNumber() {
        return tableNumber;
    }

    public Integer getGuests() {
        return guests;
    }

    public Long getWaiterId() {
        return waiterId;
    }

    public VisitStatus getStatus() {
        return status;
    }

    public OffsetDateTime getOpenedAt() {
        return openedAt;
    }

    public OffsetDateTime getBillRequestedAt() {
        return billRequestedAt;
    }

    public OffsetDateTime getPaidAt() {
        return paidAt;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }
}
