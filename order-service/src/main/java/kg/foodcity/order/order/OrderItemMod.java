package kg.foodcity.order.order;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/** Выбранный модификатор позиции — снимок названий группы и варианта на обоих языках (решение AT-00 №19). */
@Entity
@Table(name = "order_item_mod")
public class OrderItemMod {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private OrderItem orderItem;

    private String groupNameKg;
    private String groupNameRu;
    private String optionNameKg;
    private String optionNameRu;
    private BigDecimal priceDelta;

    protected OrderItemMod() {
    }

    public OrderItemMod(String groupNameKg, String groupNameRu, String optionNameKg, String optionNameRu,
            BigDecimal priceDelta) {
        this.groupNameKg = groupNameKg;
        this.groupNameRu = groupNameRu;
        this.optionNameKg = optionNameKg;
        this.optionNameRu = optionNameRu;
        this.priceDelta = priceDelta;
    }

    void setOrderItem(OrderItem orderItem) {
        this.orderItem = orderItem;
    }

    public String getGroupNameKg() {
        return groupNameKg;
    }

    public String getGroupNameRu() {
        return groupNameRu;
    }

    public String getOptionNameKg() {
        return optionNameKg;
    }

    public String getOptionNameRu() {
        return optionNameRu;
    }

    public BigDecimal getPriceDelta() {
        return priceDelta;
    }
}
