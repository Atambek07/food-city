package kg.foodcity.order.order;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

/**
 * Адрес доставки заказа (ТЗ §6.5), одна строка на заказ: ключ — {@code order_id}.
 * Курьера, «В пути» и «Доставлено» заполнит касса (AT-07).
 */
@Entity
@Table(name = "delivery")
public class Delivery {

    @Id
    private Long orderId;

    @MapsId
    @OneToOne
    @JoinColumn(name = "order_id")
    private Order order;

    private String address;
    private String landmark;
    private String entrance;
    private String floor;
    private String apartment;
    private String comment;
    private Long courierId;
    // снимок курьера (AT-08): гость видит имя и телефон после «В пути»
    private String courierName;
    private String courierPhone;
    private OffsetDateTime sentAt;
    private OffsetDateTime deliveredAt;

    protected Delivery() {
    }

    public Delivery(String address, String landmark, String entrance, String floor, String apartment, String comment) {
        this.address = address;
        this.landmark = landmark;
        this.entrance = entrance;
        this.floor = floor;
        this.apartment = apartment;
        this.comment = comment;
    }

    /** Курьер назначен, заказ «В пути» (AT-08). */
    public void sendWith(Long courierId, String name, String phone, OffsetDateTime at) {
        this.courierId = courierId;
        this.courierName = name;
        this.courierPhone = phone;
        this.sentAt = at;
    }

    public void markDelivered(OffsetDateTime at) {
        this.deliveredAt = at;
    }

    public Long getCourierId() {
        return courierId;
    }

    public String getCourierName() {
        return courierName;
    }

    public String getCourierPhone() {
        return courierPhone;
    }

    void setOrder(Order order) {
        this.order = order;
    }

    public String getAddress() {
        return address;
    }

    public String getLandmark() {
        return landmark;
    }

    public String getEntrance() {
        return entrance;
    }

    public String getFloor() {
        return floor;
    }

    public String getApartment() {
        return apartment;
    }

    public String getComment() {
        return comment;
    }

    public OffsetDateTime getSentAt() {
        return sentAt;
    }

    public OffsetDateTime getDeliveredAt() {
        return deliveredAt;
    }
}
