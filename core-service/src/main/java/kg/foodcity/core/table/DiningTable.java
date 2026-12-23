package kg.foodcity.core.table;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Стол в зале (ТЗ §6.1): номер «1-07», вместимость, секретный {@code qrToken} для QR-кода на столе.
 * Класс не называется {@code Table}: так называется аннотация JPA, и таблица в БД — {@code dining_table}
 * ({@code table} — зарезервированное слово SQL).
 * <p>
 * Зал хранится как {@code hallId}, без связи {@code @ManyToOne}: так же, как {@code venueId} у пользователя.
 * Название зала для ответа API сервис берёт из {@code HallRepository}.
 */
@Entity
@Table(name = "dining_table")
public class DiningTable {

    // IDENTITY: id выдаёт PostgreSQL при INSERT (bigint generated always as identity в V4__hall_and_table.sql)
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "hall_id", nullable = false)
    private Long hallId;

    /** Номер для людей, например «1-07». Уникален внутри зала: UNIQUE (hall_id, number). */
    @Column(nullable = false)
    private String number;

    @Column(nullable = false)
    private int capacity;

    /** Секрет в QR на столе (/t/{token}). Выдаёт сервер при создании и больше не меняет. */
    @Column(name = "qr_token", nullable = false, unique = true, length = 32)
    private String qrToken;

    /** Стол можно бронировать (ТЗ §6.1). */
    @Column(nullable = false)
    private boolean bookable;

    /** Зона, в которую входит стол (AT-10); null — стол сам по себе. */
    @Column(name = "zone_id")
    private Long zoneId;

    /** Стол в работе. Вместо удаления стола с бронями его выключают (active = false). */
    @Column(nullable = false)
    private boolean active = true;

    public Long getId() {
        return id;
    }

    public Long getHallId() {
        return hallId;
    }

    public void setHallId(Long hallId) {
        this.hallId = hallId;
    }

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public int getCapacity() {
        return capacity;
    }

    public void setCapacity(int capacity) {
        this.capacity = capacity;
    }

    public String getQrToken() {
        return qrToken;
    }

    public void setQrToken(String qrToken) {
        this.qrToken = qrToken;
    }

    public boolean isBookable() {
        return bookable;
    }

    public void setBookable(boolean bookable) {
        this.bookable = bookable;
    }

    public Long getZoneId() {
        return zoneId;
    }

    public void setZoneId(Long zoneId) {
        this.zoneId = zoneId;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
