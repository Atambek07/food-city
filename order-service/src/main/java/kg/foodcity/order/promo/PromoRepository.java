package kg.foodcity.order.promo;

import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface PromoRepository extends JpaRepository<Promo, Long> {

    Optional<Promo> findByCode(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Promo p WHERE p.id = ?1")
    Optional<Promo> findForUpdateById(Long id);

    boolean existsByCodeAndIdNot(String code, Long id);

    List<Promo> findAllByOrderByIdDesc();

    /** Атомарный лимит (docs/db/order.md): 0 строк — последний слот уже занят. */
    @Modifying
    @Query(value = "UPDATE promo SET used_count = used_count + 1 "
            + "WHERE id = ?1 AND (usage_limit IS NULL OR used_count < usage_limit)", nativeQuery = true)
    int incrementUsage(Long promoId);

    @Modifying
    @Query(value = "UPDATE promo SET used_count = used_count - 1 WHERE id = ?1 AND used_count > 0",
            nativeQuery = true)
    int decrementUsage(Long promoId);

    @Modifying
    @Query(value = "INSERT INTO promo_usage (promo_id, order_id, phone) VALUES (?1, ?2, ?3)", nativeQuery = true)
    void insertUsage(Long promoId, Long orderId, String phone);

    @Query(value = "SELECT count(*) FROM promo_usage WHERE promo_id = ?1 AND phone = ?2", nativeQuery = true)
    int countUsageByPhone(Long promoId, String phone);

    /** Удаляет использование заказа и отдаёт его промокод (пусто — уже возвращено). */
    @Transactional
    @Query(value = "DELETE FROM promo_usage WHERE order_id = ?1 RETURNING promo_id", nativeQuery = true)
    List<Long> releaseUsage(Long orderId);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM promo_usage WHERE promo_id = ?1)", nativeQuery = true)
    boolean isUsed(Long promoId);
}
