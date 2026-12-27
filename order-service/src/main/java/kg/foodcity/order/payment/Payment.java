package kg.foodcity.order.payment;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Платёж магазина (ТЗ §6.7, §9): за заказ ({@code orderId}) или депозит брони ({@code reservationId}).
 * Заказ хранится id, без связи JPA: платёж не тянет заказ в память, а заказ читается только под блокировкой
 * (OrderStatusService). Статусы (ТЗ §10): {@code PENDING → PAID → REFUNDED}, {@code PENDING → FAILED | EXPIRED}.
 */
@Entity
@Table(name = "payment")
public class Payment {

    public enum Provider { CASH, TRAINING_BANK }

    public enum Status { PENDING, PAID, FAILED, EXPIRED, REFUNDED }

    /** Способ (решение AT-00 №12): на месте — CASH, CARD, QR (QR-терминал заведения, просто отметка); онлайн — ONLINE. */
    public enum Method { CASH, CARD, QR, ONLINE, AGGREGATOR }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long orderId;
    private Long reservationId;

    /** Токен брони для {@code /pay/{id}?token=} — только у депозита (AT-10c); у платежа заказа null. */
    private String accessToken;

    @Enumerated(EnumType.STRING)
    private Provider provider;

    private BigDecimal amount;
    private BigDecimal refundedAmount = BigDecimal.ZERO.setScale(2);

    @Enumerated(EnumType.STRING)
    private Status status;

    @Enumerated(EnumType.STRING)
    private Method method;

    // кто отметил «Оплачено» на месте (решение «Оплачено у официанта и кассира»), у онлайн-платежа null
    private String paidBy;

    /** Ключ запроса оплаты стола (R4a, V23): повтор того же запроса не создаёт второй платёж заказа. */
    private String idempotencyKey;

    /** Кассовая смена, в которую легли наличные (V25); у карты, QR и онлайн — null. */
    private Long cashShiftId;

    private String providerRef;
    private OffsetDateTime createdAt;
    private OffsetDateTime paidAt;

    // депозит брони: core ответил на deposit-paid (204 или 409), повторять не нужно (AT-10b)
    private OffsetDateTime depositNotifiedAt;
    private int depositNotifyAttempts;
    private OffsetDateTime depositNextRetryAt;
    private OffsetDateTime depositNotifyFailedAt;

    // callback банка и отмена заказа могут прийти одновременно (решение №20)
    @Version
    private long version;

    protected Payment() {
    }

    public Payment(Long orderId, Long reservationId, Provider provider, BigDecimal amount, OffsetDateTime createdAt) {
        this.orderId = orderId;
        this.reservationId = reservationId;
        this.provider = provider;
        this.amount = amount;
        this.status = Status.PENDING;
        this.method = Method.ONLINE;
        this.createdAt = createdAt;
    }

    /** Деньги приняты на месте (у стола или на кассе): платёж сразу {@code PAID}. */
    static Payment onSite(Long orderId, BigDecimal amount, Method method, String paidBy, OffsetDateTime now,
            Long cashShiftId) {
        // наличные без смены не сошлись бы при сверке кассы
        if (method == Method.CASH && cashShiftId == null) {
            throw new IllegalStateException("Наличный платёж без кассовой смены");
        }
        Payment payment = new Payment(orderId, null, Provider.CASH, amount, now);
        payment.cashShiftId = method == Method.CASH ? cashShiftId : null;
        payment.method = method;
        payment.paidBy = paidBy;
        payment.paidAt = now;
        payment.status = Status.PAID;
        return payment;
    }

    static Payment onSite(Long orderId, BigDecimal amount, Method method, String paidBy, OffsetDateTime now,
            Long cashShiftId, String idempotencyKey) {
        Payment payment = onSite(orderId, amount, method, paidBy, now, cashShiftId);
        payment.idempotencyKey = idempotencyKey;
        return payment;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    /** Сколько ещё можно вернуть. */
    public BigDecimal refundable() {
        return amount.subtract(refundedAmount);
    }

    void addRefund(BigDecimal refund) {
        refundedAmount = refundedAmount.add(refund);
    }

    public Long getId() {
        return id;
    }

    public Long getOrderId() {
        return orderId;
    }

    public Long getReservationId() {
        return reservationId;
    }

    public Provider getProvider() {
        return provider;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getRefundedAmount() {
        return refundedAmount;
    }

    public Status getStatus() {
        return status;
    }

    void setStatus(Status status) {
        this.status = status;
    }

    public Method getMethod() {
        return method;
    }

    public String getPaidBy() {
        return paidBy;
    }

    public String getProviderRef() {
        return providerRef;
    }

    public String getAccessToken() {
        return accessToken;
    }

    void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    void setProviderRef(String providerRef) {
        this.providerRef = providerRef;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getPaidAt() {
        return paidAt;
    }

    void setPaidAt(OffsetDateTime paidAt) {
        this.paidAt = paidAt;
    }

    public OffsetDateTime getDepositNotifiedAt() {
        return depositNotifiedAt;
    }

    void setDepositNotifiedAt(OffsetDateTime depositNotifiedAt) {
        this.depositNotifiedAt = depositNotifiedAt;
    }

    public int getDepositNotifyAttempts() {
        return depositNotifyAttempts;
    }

    public OffsetDateTime getDepositNotifyFailedAt() {
        return depositNotifyFailedAt;
    }

    /** Неудачная попытка deposit-paid: следующая — в {@code nextRetryAt}. */
    void recordDepositNotifyFailure(OffsetDateTime nextRetryAt) {
        depositNotifyAttempts++;
        depositNextRetryAt = nextRetryAt;
    }

    /** Попытки исчерпаны — нужен человек (ставится один раз, повторы продолжаются). */
    void markDepositNotifyFailed(OffsetDateTime failedAt) {
        depositNotifyFailedAt = failedAt;
    }
}
