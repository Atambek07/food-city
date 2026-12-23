package kg.foodcity.order.bank;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface BankPaymentRepository extends JpaRepository<BankPayment, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from BankPayment b where b.id = :id")
    Optional<BankPayment> findByIdForUpdate(String id);

    /** Результат есть, а магазин его ещё не принял — банк повторит callback (пока не исчерпан предел попыток). */
    @Query("""
            select b.id from BankPayment b
            where b.callbackSentAt is null and b.callbackAttempts < :maxAttempts
              and b.status in (kg.foodcity.order.bank.BankPayment.Status.PAID,
                               kg.foodcity.order.bank.BankPayment.Status.FAILED)
            order by b.createdAt""")
    List<String> findUndeliveredIds(int maxAttempts);
}
