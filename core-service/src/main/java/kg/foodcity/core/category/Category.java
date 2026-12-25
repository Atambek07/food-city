package kg.foodcity.core.category;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Категория (раздел) меню одной точки: «Супы», «Пицца», «Напитки» (ТЗ §6.2).
 * Точку задаёт только сервер — из токена менеджера, не из запроса.
 */
@Entity
@Table(name = "category")
public class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // id точки без @ManyToOne: сервису нужна только проверка «своя точка», саму точку не загружаем
    @Column(name = "venue_id", nullable = false)
    private Long venueId;

    @Column(name = "name_kg", nullable = false)
    private String nameKg;

    @Column(name = "name_ru", nullable = false)
    private String nameRu;

    // в БД строкой ('HOT'), не номером: порядок значений в enum можно менять без порчи данных
    @Enumerated(EnumType.STRING)
    @Column(name = "station")
    private Station station;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public Long getId() {
        return id;
    }

    public Long getVenueId() {
        return venueId;
    }

    public void setVenueId(Long venueId) {
        this.venueId = venueId;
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

    public Station getStation() {
        return station;
    }

    public void setStation(Station station) {
        this.station = station;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }
}
