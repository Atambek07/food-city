package kg.foodcity.order.order;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface OrderRepository extends JpaRepository<Order, Long> {

    Optional<Order> findByPublicToken(String publicToken);

    Optional<Order> findByIdempotencyKey(String idempotencyKey);

    @Query("select o.id from Order o where o.publicToken = :token")
    Optional<Long> findIdByPublicToken(String token);

    /** {@code SELECT ... FOR UPDATE}: смены статуса одного заказа идут по очереди (см. OrderStatusService). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findByIdForUpdate(Long id);

    /** Активные неоплаченные заказы «на месте» по телефону — для лимита ⚠ {@code cashier.unpaid_per_phone}. */
    @Query("""
            select count(o) from Order o
            where o.phone = :phone
              and o.paymentMethod = kg.foodcity.order.order.PaymentMethod.CASH
              and o.paymentStatus = kg.foodcity.order.order.PaymentStatus.UNPAID
              and o.status not in (kg.foodcity.order.order.OrderStatus.COMPLETED,
                                   kg.foodcity.order.order.OrderStatus.CANCELLED)""")
    long countUnpaidByPhone(String phone);

    /**
     * То же по столу: не больше одного такого заказа на стол (решение 2026-12-22, защита от «шуточных» заказов).
     * Стол определяется залом и номером.
     */
    @Query("""
            select count(o) from Order o
            where o.hallId = :hallId and o.tableNumber = :tableNumber
              and o.paymentMethod = kg.foodcity.order.order.PaymentMethod.CASH
              and o.paymentStatus = kg.foodcity.order.order.PaymentStatus.UNPAID
              and o.status not in (kg.foodcity.order.order.OrderStatus.COMPLETED,
                                   kg.foodcity.order.order.OrderStatus.CANCELLED)""")
    long countUnpaidByTable(Long hallId, String tableNumber);
}
