package kg.foodcity.core.modifier;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Группа модификаторов блюда: «Каша: рисовая/пшённая/овсяная» (SINGLE), «Добавки к чаю» (MULTI) — ТЗ §6.2.
 * Точки в таблице нет: группа принадлежит блюду, а блюдо — точке. Владение сервис проверяет через блюдо.
 * Удалили блюдо — его группы и варианты удаляет сама БД (ON DELETE CASCADE в V6).
 */
@Entity
@Table(name = "modifier_group")
public class ModifierGroup {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // id блюда без @ManyToOne: для проверки «своя точка» сервис сам загружает блюдо
    @Column(name = "dish_id", nullable = false)
    private Long dishId;

    @Column(name = "name_kg", nullable = false)
    private String nameKg;

    @Column(name = "name_ru", nullable = false)
    private String nameRu;

    // в БД строкой ('SINGLE'), не номером: порядок значений в enum можно менять без порчи данных
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private ModifierType type;

    @Column(name = "min_select", nullable = false)
    private int minSelect;

    @Column(name = "max_select", nullable = false)
    private int maxSelect;

    @Column(name = "required", nullable = false)
    private boolean required;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public Long getId() {
        return id;
    }

    public Long getDishId() {
        return dishId;
    }

    public void setDishId(Long dishId) {
        this.dishId = dishId;
    }

    public String getNameKg() {
        return nameKg;
    }

    public void setNameKg(String nameKg) {
        this.nameKg = nameKg;
    }

    public String getNameRu() {
        return nameRu;
    }

    public void setNameRu(String nameRu) {
        this.nameRu = nameRu;
    }

    public ModifierType getType() {
        return type;
    }

    public void setType(ModifierType type) {
        this.type = type;
    }

    public int getMinSelect() {
        return minSelect;
    }

    public void setMinSelect(int minSelect) {
        this.minSelect = minSelect;
    }

    public int getMaxSelect() {
        return maxSelect;
    }

    public void setMaxSelect(int maxSelect) {
        this.maxSelect = maxSelect;
    }

    public boolean isRequired() {
        return required;
    }

    public void setRequired(boolean required) {
        this.required = required;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }
}
