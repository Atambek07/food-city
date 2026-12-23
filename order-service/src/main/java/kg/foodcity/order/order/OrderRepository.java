package kg.foodcity.order.order;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface OrderRepository extends JpaRepository<Order, Long> {

    Optional<Order> findByPublicToken(String publicToken);

    Optional<Order> findByIdempotencyKey(String idempotencyKey);

    /** Активные неоплаченные заказы «на месте» по телефону — для лимита ⚠ {@code cashier.unpaid_per_phone}. */
    @Query("""
            select count(o) from Order o
            where o.phone = :phone
              and o.paymentMethod = kg.foodcity.order.order.PaymentMethod.CASH
              and o.paymentStatus = kg.foodcity.order.order.PaymentStatus.UNPAID
              and o.status not in (kg.foodcity.order.order.OrderStatus.COMPLETED,
                                   kg.foodcity.order.order.OrderStatus.CANCELLED)""")
    long countUnpaidByPhone(String phone);

    /** То же по столу: не больше одного такого заказа на стол (решение 2026-12-22, защита от «шуточных» заказов). */
    @Query("""
            select count(o) from Order o
            where o.tableNumber = :tableNumber
              and o.paymentMethod = kg.foodcity.order.order.PaymentMethod.CASH
              and o.paymentStatus = kg.foodcity.order.order.PaymentStatus.UNPAID
              and o.status not in (kg.foodcity.order.order.OrderStatus.COMPLETED,
                                   kg.foodcity.order.order.OrderStatus.CANCELLED)""")
    long countUnpaidByTable(String tableNumber);
}
