package kg.foodcity.core.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Зона зала — группа столов, которая бронируется целиком (банкет; ТЗ §6.6, §9). Столы зоны ссылаются на неё
 * через {@code dining_table.zone_id}. Зал хранится как {@code hallId}, без {@code @ManyToOne} — как у стола.
 */
@Entity
@Table(name = "zone")
public class Zone {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "hall_id", nullable = false)
    private Long hallId;

    @Column(name = "name_kg", nullable = false)
    private String nameKg;

    @Column(name = "name_ru", nullable = false)
    private String nameRu;

    @Column(nullable = false)
    private int capacity;

    public Long getId() {
        return id;
    }

    public Long getHallId() {
        return hallId;
    }

    public void setHallId(Long hallId) {
        this.hallId = hallId;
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

    public int getCapacity() {
        return capacity;
    }

    public void setCapacity(int capacity) {
        this.capacity = capacity;
    }
}
