package kg.foodcity.core.booking;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** Доступ к таблице {@code zone}. */
public interface ZoneRepository extends JpaRepository<Zone, Long> {

    List<Zone> findAllByOrderByHallIdAscIdAsc();

    boolean existsByHallId(Long hallId);

    /**
     * Строка зоны под блокировкой до конца транзакции. Бронь зоны и бронь стола этой зоны EXCLUDE не сравнивает
     * (разные колонки), поэтому обе брони сначала берут этот замок — проверка «зона/её столы свободны» без гонки.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select z from Zone z where z.id = :id")
    Optional<Zone> findByIdForUpdate(Long id);
}
