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
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** Позиция подзаказа — снимок блюда на момент заказа: названия KG/RU, цех, цена с модификаторами (ADR 0005). */
@Entity
@Table(name = "order_item")
public class OrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private VenueOrder venueOrder;

    // ссылка на блюдо в core только для отчётов (топ-блюд), без FK
    private Long dishId;
    private String nameKg;
    private String nameRu;

    @Enumerated(EnumType.STRING)
    private Station station;

    private BigDecimal unitPrice;
    private int qty;
    private String comment;
    private BigDecimal lineTotal;
    private OffsetDateTime readyAt;
    // блюдо из комбо (AT-14a): название комбо на обоих языках, иначе null
    private String comboNameKg;
    private String comboNameRu;

    @OneToMany(mappedBy = "orderItem", cascade = CascadeType.ALL)
    @OrderBy("id")
    private List<OrderItemMod> mods = new ArrayList<>();

    protected OrderItem() {
    }

    public OrderItem(Long dishId, String nameKg, String nameRu, Station station, BigDecimal unitPrice, int qty,
            String comment, BigDecimal lineTotal) {
        this.dishId = dishId;
        this.nameKg = nameKg;
        this.nameRu = nameRu;
        this.station = station;
        this.unitPrice = unitPrice;
        this.qty = qty;
        this.comment = comment;
        this.lineTotal = lineTotal;
    }

    public void setCombo(String nameKg, String nameRu) {
        this.comboNameKg = nameKg;
        this.comboNameRu = nameRu;
    }

    public String getComboNameKg() {
        return comboNameKg;
    }

    public String getComboNameRu() {
        return comboNameRu;
    }

    public void addMod(OrderItemMod mod) {
        mod.setOrderItem(this);
        mods.add(mod);
    }

    void setVenueOrder(VenueOrder venueOrder) {
        this.venueOrder = venueOrder;
    }

    public Long getId() {
        return id;
    }

    public Long getDishId() {
        return dishId;
    }

    public String getNameKg() {
        return nameKg;
    }

    public String getNameRu() {
        return nameRu;
    }

    public Station getStation() {
        return station;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public int getQty() {
        return qty;
    }

    public String getComment() {
        return comment;
    }

    public BigDecimal getLineTotal() {
        return lineTotal;
    }

    public OffsetDateTime getReadyAt() {
        return readyAt;
    }

    /** Цех отметил позицию готовой (ТЗ §6.2); повторная отметка время не сдвигает. */
    public void markReady(OffsetDateTime at) {
        if (readyAt == null) {
            readyAt = at;
        }
    }

    /** Откат «Готово» (R3c): позицию снова готовят. */
    void clearReady() {
        readyAt = null;
    }

    public List<OrderItemMod> getMods() {
        return mods;
    }
}
