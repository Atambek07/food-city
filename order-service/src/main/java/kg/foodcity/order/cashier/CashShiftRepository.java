package kg.foodcity.order.cashier;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface CashShiftRepository extends JpaRepository<CashShift, Long> {

    @Query("select s from CashShift s where s.cashierId = :cashierId and s.closedAt is null")
    Optional<CashShift> findOpen(Long cashierId);

    /** Внесение и закрытие — FOR UPDATE: закрытие ждёт платежи и внесения, начатые раньше. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CashShift s where s.cashierId = :cashierId and s.closedAt is null")
    Optional<CashShift> findOpenForUpdate(Long cashierId);

    /** Приём наличных — FOR SHARE: платежи идут параллельно, а закрытие смены ждёт их коммита. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select s from CashShift s where s.cashierId = :cashierId and s.closedAt is null")
    Optional<CashShift> findOpenForShare(Long cashierId);

    List<CashShift> findTop10ByCashierIdOrderByOpenedAtDesc(Long cashierId);

    /** Наличные официанта — в выбранную кассу, FOR SHARE: её закрытие ждёт коммита платежа. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select s from CashShift s where s.id = :id and s.closedAt is null")
    Optional<CashShift> findOpenByIdForShare(Long id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select s from CashShift s where s.closedAt is null order by s.id")
    List<CashShift> findAllOpenForShare();

    List<CashShift> findByClosedAtIsNullOrderById();
}
