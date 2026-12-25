package kg.foodcity.order.courier;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface CourierRepository extends JpaRepository<Courier, Long> {

    /** Весь справочник по имени (одинаковые имена — по id, чтобы порядок не прыгал). */
    List<Courier> findAllByOrderByNameAscIdAsc();

    /** Только включённые или только выключенные — параметр {@code ?active=}. */
    List<Courier> findAllByActiveOrderByNameAscIdAsc(boolean active);

    /**
     * Строка курьера под FOR UPDATE: пока идёт удаление, назначить его на доставку нельзя. Внешний ключ
     * {@code delivery_courier_fk} при назначении ждёт эту блокировку, поэтому проверка «возил ли доставки» не
     * разойдётся с параллельным назначением.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Courier c WHERE c.id = ?1")
    Optional<Courier> findForUpdateById(Long id);

    /** Есть ли доставки с этим курьером (таблица {@code delivery} той же order_db, индекс по courier_id). */
    @Query(value = "SELECT EXISTS (SELECT 1 FROM delivery WHERE courier_id = ?1)", nativeQuery = true)
    boolean hasDeliveries(Long courierId);
}
