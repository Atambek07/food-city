package kg.foodcity.core.table;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;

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

    @Version
    private long version;

    public long getVersion() { return version; }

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

    /** Тип места (ТЗ v1.0 §6.8); null — не задан. */
    @Enumerated(EnumType.STRING)
    @Column(name = "seat_type", length = 20)
    private SeatType seatType;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private TableShape shape;

    /** Положение на плане этажа в условных единицах 0–1000 (V53); null — стол ещё не размещён на плане. */
    @Column(name = "pos_x", precision = 7, scale = 2)
    private BigDecimal posX;

    @Column(name = "pos_y", precision = 7, scale = 2)
    private BigDecimal posY;

    /** Поворот в градусах 0–359. */
    @Column(nullable = false)
    private int rotation;

    @Column(precision = 6, scale = 2)
    private BigDecimal width;

    @Column(precision = 6, scale = 2)
    private BigDecimal height;

    /** Демонстрационный стол (DEMO): реальной планировки ещё нет, такие столы явно помечены в админке. */
    @Column(name = "is_demo", nullable = false)
    private boolean demo;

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

    public SeatType getSeatType() {
        return seatType;
    }

    public void setSeatType(SeatType seatType) {
        this.seatType = seatType;
    }

    public TableShape getShape() {
        return shape;
    }

    public void setShape(TableShape shape) {
        this.shape = shape;
    }

    public BigDecimal getPosX() {
        return posX;
    }

    public void setPosX(BigDecimal posX) {
        this.posX = posX;
    }

    public BigDecimal getPosY() {
        return posY;
    }

    public void setPosY(BigDecimal posY) {
        this.posY = posY;
    }

    public int getRotation() {
        return rotation;
    }

    public void setRotation(int rotation) {
        this.rotation = rotation;
    }

    public BigDecimal getWidth() {
        return width;
    }

    public void setWidth(BigDecimal width) {
        this.width = width;
    }

    public BigDecimal getHeight() {
        return height;
    }

    public void setHeight(BigDecimal height) {
        this.height = height;
    }

    public boolean isDemo() {
        return demo;
    }

    public void setDemo(boolean demo) {
        this.demo = demo;
    }
}
