package kg.foodcity.order.courier;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Курьер (ТЗ §6.5, §9): запись в справочнике без входа в систему. Ведёт ADMIN, на доставку назначает кассир (AT-08).
 * Выключенный ({@code active = false}) остаётся в справочнике, но назначить его нельзя.
 */
@Entity
@Table(name = "courier")
public class Courier {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;
    private String phone;
    private boolean active;

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getPhone() {
        return phone;
    }

    public boolean isActive() {
        return active;
    }

    /** Все поля из формы админа сразу: POST и PUT заполняют курьера одинаково. */
    void apply(String name, String phone, boolean active) {
        this.name = name;
        this.phone = phone;
        this.active = active;
    }
}
