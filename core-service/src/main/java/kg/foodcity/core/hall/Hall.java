package kg.foodcity.core.hall;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Зал = этаж фуд-холла: «1 этаж», «2 этаж», «3 этаж» (ТЗ §6.1). В зале стоят столы ({@code DiningTable}).
 * Entity — только отражение таблицы {@code hall}; наружу её не отдаём, для API есть DTO в {@code dto/}.
 */
@Entity
@Table(name = "hall")
public class Hall {

    // IDENTITY: id выдаёт PostgreSQL при INSERT (bigint generated always as identity в V4__hall_and_table.sql)
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name_kg", nullable = false)
    private String nameKg;

    @Column(name = "name_ru", nullable = false)
    private String nameRu;

    // short, потому что в таблице smallint: Hibernate (ddl-auto: validate) сверяет тип и не стартует при int
    @Column(nullable = false)
    private short floor;

    /** «Доступен для брони» (ТЗ §6.6): по этому флагу бронь (AT-10) решает, можно ли бронировать столы зала. */
    @Column(nullable = false)
    private boolean bookable;

    public Long getId() {
        return id;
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

    public short getFloor() {
        return floor;
    }

    public void setFloor(short floor) {
        this.floor = floor;
    }

    public boolean isBookable() {
        return bookable;
    }

    public void setBookable(boolean bookable) {
        this.bookable = bookable;
    }
}
