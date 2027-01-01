package kg.foodcity.order.order;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface OrderRepository extends JpaRepository<Order, Long>, JpaSpecificationExecutor<Order> {

    /** Список админки (Specification): доставка в том же select — обратный @OneToOne иначе +1 запрос на заказ. */
    @Override
    @EntityGraph(attributePaths = "delivery")
    Page<Order> findAll(Specification<Order> spec, Pageable pageable);

    boolean existsBySourceAndExternalRef(OrderSource source, String externalRef);

    Optional<Order> findByPublicToken(String publicToken);

    /** Заказы подписок Telegram-чата для {@code /status} (их не больше 20 — лимит чата). */
    List<Order> findByPublicTokenInOrderByIdDesc(Collection<String> publicTokens);

    Optional<Order> findByIdempotencyKey(String idempotencyKey);

    /** Последний предзаказ брони (AT-10b): живой, а если все отменены — последний отменённый. */
    Optional<Order> findFirstByReservationIdOrderByIdDesc(Long reservationId);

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

    /** Зал заказа без его загрузки (0 — не заказ за столом): официант проверяет «свой зал» до перехода (заказ грузится под блокировкой). */
    @Query("select coalesce(o.hallId, 0) from Order o where o.id = :id")
    Optional<Long> findHallIdById(Long id);

    /** Заказы клиента для «Мои заказы», свежие сверху (индекс orders_customer_idx). */
    @EntityGraph(attributePaths = "delivery") // обратный @OneToOne грузится жадно — без графа +1 select на заказ
    List<Order> findTop50ByCustomerIdOrderByCreatedAtDescIdDesc(Long customerId);

    /** Касса: поиск по номеру — номер сбрасывается каждый день, поэтому свежие сверху. */
    List<Order> findTop20ByNumberOrderByCreatedAtDesc(int number);

    /** Касса: поиск по последним цифрам телефона. */
    List<Order> findTop20ByPhoneEndingWithOrderByCreatedAtDesc(String digits);

    /** Касса без запроса: незавершённые заказы, свежие сверху (иначе 200 зависших старых вытеснят новые). */
    List<Order> findTop200ByStatusNotInOrderByCreatedAtDesc(Collection<OrderStatus> finished);

    /** Gauge {@code foodcity.orders.active} (OrderMetrics). */
    long countByStatusNotIn(Collection<OrderStatus> finished);

    /** Счёт стола: неоплаченные живые заказы стола за рабочий день (номер стола глобально уникален, AT-03 №12). */
    @Query("""
            select o from Order o
            where o.tableNumber = :tableNumber and o.businessDate = :businessDate
              and o.paymentStatus in (kg.foodcity.order.order.PaymentStatus.UNPAID,
                                      kg.foodcity.order.order.PaymentStatus.PENDING)
              and o.status <> kg.foodcity.order.order.OrderStatus.CANCELLED
            order by o.createdAt, o.id""")
    List<Order> findUnpaidByTable(String tableNumber, LocalDate businessDate);

    @Query("select o from Order o where o.visitId in :visitIds order by o.createdAt")
    List<Order> findByVisitIds(Collection<Long> visitIds);
}
