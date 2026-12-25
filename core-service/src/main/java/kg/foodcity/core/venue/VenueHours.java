package kg.foodcity.core.venue;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnTransformer;

/**
 * Часы работы точки за один день недели (таблица {@code venue_hours}, V8; ТЗ §9). Одна строка на день.
 * <p>
 * Время — строка «HH:mm», а не {@code LocalTime}: в LocalTime нет 24:00, и Hibernate молча превращает 24:00 в 00:00
 * (проверено на PostgreSQL 16 в BK-08: 10:00–24:00 читалось как 10:00–00:00). В БД колонка — настоящий {@code time}
 * (как в ТЗ): читаем её через {@code to_char}, пишем через {@code CAST(? AS time)}, поэтому «24:00» доходит до базы и
 * обратно без изменений. Формат строки проверяет DTO запроса, порядок open &lt; close — ещё и CHECK в БД.
 */
@Entity
@Table(name = "venue_hours")
public class VenueHours {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // id точки без @ManyToOne, как у категорий: саму точку здесь не загружаем
    @Column(name = "venue_id", nullable = false)
    private Long venueId;

    /** ISO: 1 = понедельник … 7 = воскресенье, как {@link java.time.DayOfWeek#getValue()}. */
    @Column(name = "day_of_week", nullable = false)
    private short dayOfWeek;

    @Column(name = "open_time", nullable = false, columnDefinition = "time")
    @ColumnTransformer(read = "to_char(open_time, 'HH24:MI')", write = "CAST(? AS time)")
    private String openTime;

    /** «24:00» — работает до полуночи (до конца этого дня). */
    @Column(name = "close_time", nullable = false, columnDefinition = "time")
    @ColumnTransformer(read = "to_char(close_time, 'HH24:MI')", write = "CAST(? AS time)")
    private String closeTime;

    public Long getId() {
        return id;
    }

    public Long getVenueId() {
        return venueId;
    }

    public void setVenueId(Long venueId) {
        this.venueId = venueId;
    }

    public short getDayOfWeek() {
        return dayOfWeek;
    }

    public void setDayOfWeek(short dayOfWeek) {
        this.dayOfWeek = dayOfWeek;
    }

    public String getOpenTime() {
        return openTime;
    }

    public void setOpenTime(String openTime) {
        this.openTime = openTime;
    }

    public String getCloseTime() {
        return closeTime;
    }

    public void setCloseTime(String closeTime) {
        this.closeTime = closeTime;
    }
}
