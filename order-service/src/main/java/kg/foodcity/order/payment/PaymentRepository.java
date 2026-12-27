package kg.foodcity.order.payment;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> findByIdForUpdate(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.orderId = :orderId order by p.id")
    List<Payment> findByOrderIdForUpdate(Long orderId);

    /** id заказа без загрузки платежа (0 — депозит брони): платёж читаем только после блокировки заказа. */
    @Query("select coalesce(p.orderId, 0) from Payment p where p.id = :id")
    Optional<Long> findOrderIdOrZero(Long id);

    /** Текущий (последний) платёж заказа для {@code Order.paymentId}; null — платежей нет. */
    @Query("select max(p.id) from Payment p where p.orderId = :orderId")
    Long findLastIdByOrderId(Long orderId);

    /** Уже оплачено по заказам (R4a): пары [orderId, сумма PAID-платежей за вычетом возвратов]. */
    @Query("""
            select p.orderId, sum(p.amount - p.refundedAmount) from Payment p
            where p.orderId in :orderIds and p.status = kg.foodcity.order.payment.Payment.Status.PAID
            group by p.orderId""")
    List<Object[]> paidNetByOrderIds(Collection<Long> orderIds);

    boolean existsByIdempotencyKey(String idempotencyKey);

    /** Выручка сотрудника за период (кассовая смена R4b): пары [способ, сумма PAID за вычетом возвратов]. */
    @Query("""
            select p.method, sum(p.amount - p.refundedAmount) from Payment p
            where p.paidBy = :paidBy and p.status = kg.foodcity.order.payment.Payment.Status.PAID
              and p.paidAt >= :from and p.paidAt < :to
            group by p.method""")
    List<Object[]> salesByMethod(String paidBy, OffsetDateTime from, OffsetDateTime to);

    /** Наличные, легшие в кассовую смену (V25), за вычетом возвратов. */
    @Query("""
            select coalesce(sum(p.amount - p.refundedAmount), 0) from Payment p
            where p.cashShiftId = :shiftId and p.status = kg.foodcity.order.payment.Payment.Status.PAID""")
    java.math.BigDecimal cashByShift(Long shiftId);

    /** То же для списка кассы одним запросом: пары [orderId, max(id)]; у заказа без платежей пары нет. */
    @Query("select p.orderId, max(p.id) from Payment p where p.orderId in :orderIds group by p.orderId")
    List<Object[]> findLastIdsByOrderIds(Collection<Long> orderIds);

    /** Депозит брони, который ждёт оплаты или оплачен: повтор запроса core не создаёт второй. */
    @Query("""
            select p from Payment p
            where p.reservationId = :reservationId
              and p.status in (kg.foodcity.order.payment.Payment.Status.PENDING,
                               kg.foodcity.order.payment.Payment.Status.PAID)""")
    Optional<Payment> findOpenDeposit(Long reservationId);

    /** Оплаченные депозиты, о которых core ещё не узнал и чей срок повтора подошёл (AT-10b), пачкой до 20. */
    @Query(value = """
            SELECT id FROM payment
            WHERE reservation_id IS NOT NULL AND status = 'PAID'
              AND deposit_notified_at IS NULL
              AND (deposit_next_retry_at IS NULL OR deposit_next_retry_at <= :now)
            ORDER BY id
            LIMIT 20""", nativeQuery = true)
    List<Long> findDueDepositNotifications(OffsetDateTime now);

    /** Онлайн-заказы, которые ждут оплаты дольше ⚠ {@code payment.online.timeout}. */
    @Query("""
            select o.id from Order o
            where o.paymentMethod = kg.foodcity.order.order.PaymentMethod.ONLINE
              and o.status = kg.foodcity.order.order.OrderStatus.AWAITING_PAYMENT
              and o.createdAt < :cutoff
            order by o.id""")
    List<Long> findUnpaidOnlineOrderIds(OffsetDateTime cutoff);
}
