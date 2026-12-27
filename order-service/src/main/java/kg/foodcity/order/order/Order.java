package kg.foodcity.order.order;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Заказ гостя: одна оплата, один номер F-NNNN, подзаказы по точкам (ТЗ §6.4). Деньги — только снимок на момент
 * создания (ADR 0005), core для показа заказа не нужен. Статус вычисляет {@link OrderStatus#derive}.
 */
@Entity
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private int number;
    private LocalDate businessDate;
    private String publicToken;
    private Long customerId;
    private String customerName;
    private String phone;

    @Enumerated(EnumType.STRING)
    private OrderType type;

    @Enumerated(EnumType.STRING)
    private OrderSource source = OrderSource.WEB;
    private String externalRef;

    private String tableNumber;
    private Long hallId;
    private boolean serveToTable;
    private OffsetDateTime scheduledAt;
    private Long reservationId;
    /** Обслуживание стола (R1, V19): заказы зала по одному столу; null — не зал или старый заказ. */
    private Long visitId;

    @Enumerated(EnumType.STRING)
    private OrderStatus status;

    @Enumerated(EnumType.STRING)
    private PaymentMethod paymentMethod;

    @Enumerated(EnumType.STRING)
    private PaymentStatus paymentStatus;

    private BigDecimal subtotal;
    private BigDecimal discount;
    private BigDecimal pointsUsed;
    private BigDecimal depositApplied;
    private BigDecimal deliveryFee;
    private BigDecimal total;
    private String promoCode;
    private String comment;
    private String cancelReason;

    @Enumerated(EnumType.STRING)
    private Lang lang;

    private String idempotencyKey;
    private String requestHash;
    private OffsetDateTime consentAt;
    private OffsetDateTime createdAt;

    // Два официанта/кассира меняют заказ одновременно → второй получает 409, а не тихую перезапись
    @Version
    private long version;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL)
    @OrderBy("id")
    private List<VenueOrder> venueOrders = new ArrayList<>();

    @OneToOne(mappedBy = "order", cascade = CascadeType.ALL)
    private Delivery delivery;

    public void addVenueOrder(VenueOrder venueOrder) {
        venueOrder.setOrder(this);
        venueOrders.add(venueOrder);
    }

    public void setDelivery(Delivery delivery) {
        delivery.setOrder(this);
        this.delivery = delivery;
    }

    public Long getId() {
        return id;
    }

    public int getNumber() {
        return number;
    }

    public void setNumber(int number) {
        this.number = number;
    }

    public LocalDate getBusinessDate() {
        return businessDate;
    }

    public void setBusinessDate(LocalDate businessDate) {
        this.businessDate = businessDate;
    }

    public String getPublicToken() {
        return publicToken;
    }

    public void setPublicToken(String publicToken) {
        this.publicToken = publicToken;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public void setCustomerId(Long customerId) {
        this.customerId = customerId;
    }

    public String getCustomerName() {
        return customerName;
    }

    public void setCustomerName(String customerName) {
        this.customerName = customerName;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public OrderSource getSource() {
        return source;
    }

    public String getExternalRef() {
        return externalRef;
    }

    void setSource(OrderSource source, String externalRef) {
        this.source = source;
        this.externalRef = externalRef;
    }

    public OrderType getType() {
        return type;
    }

    public void setType(OrderType type) {
        this.type = type;
    }

    public String getTableNumber() {
        return tableNumber;
    }

    public void setTableNumber(String tableNumber) {
        this.tableNumber = tableNumber;
    }

    public Long getHallId() {
        return hallId;
    }

    public void setHallId(Long hallId) {
        this.hallId = hallId;
    }

    public boolean isServeToTable() {
        return serveToTable;
    }

    public void setServeToTable(boolean serveToTable) {
        this.serveToTable = serveToTable;
    }

    public OffsetDateTime getScheduledAt() {
        return scheduledAt;
    }

    public void setScheduledAt(OffsetDateTime scheduledAt) {
        this.scheduledAt = scheduledAt;
    }

    public Long getReservationId() {
        return reservationId;
    }

    public void setReservationId(Long reservationId) {
        this.reservationId = reservationId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public void setStatus(OrderStatus status) {
        this.status = status;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public void setPaymentMethod(PaymentMethod paymentMethod) {
        this.paymentMethod = paymentMethod;
    }

    public PaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public void setPaymentStatus(PaymentStatus paymentStatus) {
        this.paymentStatus = paymentStatus;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public BigDecimal getDiscount() {
        return discount;
    }

    public BigDecimal getPointsUsed() {
        return pointsUsed;
    }

    public BigDecimal getDepositApplied() {
        return depositApplied;
    }

    public BigDecimal getDeliveryFee() {
        return deliveryFee;
    }

    public BigDecimal getTotal() {
        return total;
    }

    /** Все суммы заказа сразу: так CHECK «total сходится» в БД не увидит половину значений. */
    public void setMoney(BigDecimal subtotal, BigDecimal discount, BigDecimal pointsUsed, BigDecimal depositApplied,
            BigDecimal deliveryFee, BigDecimal total) {
        this.subtotal = subtotal;
        this.discount = discount;
        this.pointsUsed = pointsUsed;
        this.depositApplied = depositApplied;
        this.deliveryFee = deliveryFee;
        this.total = total;
    }

    /**
     * Сколько гость платит на месте: итог без подзаказов, отменённых до оплаты (их еду он не получит).
     * Счёт стола у официанта и сумма платежа на месте считаются одинаково.
     * ⚠ правило скидки при частичной отмене — ждёт владельца (возврат может превысить оплату части): скидка
     * (в т.ч. промокод точки) по подзаказам не распределяется.
     */
    public BigDecimal amountDue() {
        BigDecimal cancelled = venueOrders.stream()
                .filter(v -> v.getStatus() == VenueOrderStatus.CANCELLED)
                .map(VenueOrder::getSubtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.subtract(cancelled).max(BigDecimal.ZERO.setScale(2));
    }

    public String getPromoCode() {
        return promoCode;
    }

    public void setPromoCode(String promoCode) {
        this.promoCode = promoCode;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }

    public Lang getLang() {
        return lang;
    }

    public void setLang(Lang lang) {
        this.lang = lang;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public void setRequestHash(String requestHash) {
        this.requestHash = requestHash;
    }

    public void setConsentAt(OffsetDateTime consentAt) {
        this.consentAt = consentAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public long getVersion() {
        return version;
    }

    public List<VenueOrder> getVenueOrders() {
        return venueOrders;
    }

    public Delivery getDelivery() {
        return delivery;
    }

    public Long getVisitId() {
        return visitId;
    }

    public void setVisitId(Long visitId) {
        this.visitId = visitId;
    }
}
