package kg.foodcity.order.setting;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Строка таблицы {@code setting}: ключ → значение текстом (ADR 0006). Тип значения знает {@link SettingService}. */
@Entity
@Table(name = "setting")
public class Setting {

    @Id
    @Column(name = "key")
    private String key;

    @Column(name = "value", nullable = false)
    private String value;

    public String getKey() {
        return key;
    }

    public String getValue() {
        return value;
    }
}
