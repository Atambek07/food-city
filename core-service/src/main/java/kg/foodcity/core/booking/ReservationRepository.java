package kg.foodcity.core.booking;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/**
 * Доступ к таблице {@code reservation}. Пересечение периодов {@code [s1, e1)} и {@code [s2, e2)} —
 * {@code s1 < e2 and e1 > s2}: то же, что оператор {@code &&} у EXCLUDE, но в JPQL.
 */
public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    @Query("""
            select min(r.startsAt) from Reservation r where r.status in :statuses and r.endsAt > :now
            and (r.tableId = :tableId or r.zoneId = :zoneId)""")
    Optional<OffsetDateTime> nextBooking(Long tableId, Long zoneId, OffsetDateTime now,
            Collection<ReservationStatus> statuses);

    Optional<Reservation> findByPublicToken(String publicToken);

    /** Строка брони под блокировкой до конца транзакции: переходы статуса идут по очереди. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.id = :id")
    Optional<Reservation> findByIdForUpdate(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.publicToken = :token")
    Optional<Reservation> findByPublicTokenForUpdate(String token);

    List<Reservation> findAllByCustomerIdOrderByStartsAtDesc(Long customerId);

    /** Брони, начинающиеся в {@code [from, to)} — «брони на день» у кассира. */
    List<Reservation> findAllByStartsAtGreaterThanEqualAndStartsAtLessThanOrderByStartsAtAsc(OffsetDateTime from,
            OffsetDateTime to);

    long countByPhoneAndStatusIn(String phone, Collection<ReservationStatus> statuses);

    boolean existsByTableId(Long tableId);

    boolean existsByTableIdAndStatusIn(Long tableId, Collection<ReservationStatus> statuses);

    boolean existsByZoneIdAndStatusIn(Long zoneId, Collection<ReservationStatus> statuses);

    boolean existsByZoneId(Long zoneId);

    /** id столов, занятых активной бронью в интервале. */
    @Query("""
            select r.tableId from Reservation r
            where r.tableId is not null and r.status in :statuses and r.startsAt < :to and r.busyUntil > :from""")
    List<Long> busyTableIds(OffsetDateTime from, OffsetDateTime to, Collection<ReservationStatus> statuses);

    /** id зон, занятых активной бронью в интервале. */
    @Query("""
            select r.zoneId from Reservation r
            where r.zoneId is not null and r.status in :statuses and r.startsAt < :to and r.busyUntil > :from""")
    List<Long> busyZoneIds(OffsetDateTime from, OffsetDateTime to, Collection<ReservationStatus> statuses);

    /** Для планировщика: брони статуса, начало которых не позже {@code before}. */
    @Query("select r.id from Reservation r where r.status = :status and r.startsAt <= :before")
    List<Long> idsStartingBefore(ReservationStatus status, OffsetDateTime before);

    /** Для планировщика: брони статуса, конец которых не позже {@code before}. */
    @Query("select r.id from Reservation r where r.status = :status and r.endsAt <= :before")
    List<Long> idsEndingBefore(ReservationStatus status, OffsetDateTime before);

    /** Для планировщика: брони статуса, созданные не позже {@code before} (неоплаченный депозит). */
    @Query("select r.id from Reservation r where r.status = :status and r.createdAt <= :before")
    List<Long> idsCreatedBefore(ReservationStatus status, OffsetDateTime before);

    /** Для напоминания: подтверждённые, ещё не начались, начало до {@code before}, напоминания не было. */
    @Query("""
            select r.id from Reservation r
            where r.status = kg.foodcity.core.booking.ReservationStatus.CONFIRMED
              and r.remindedAt is null and r.startsAt > :now and r.startsAt <= :before""")
    List<Long> idsToRemind(OffsetDateTime now, OffsetDateTime before);

    /** Брони, чей предзаказ ещё надо отменить в order. */
    @Query("select r.id from Reservation r where r.preorderCancelPending = true and r.preorderCancelFailedAt is null")
    List<Long> idsWithPreorderCancel();

    /**
     * Ещё одна неудачная попытка с депозитом — условным UPDATE: если действие уже выполнил другой запуск
     * ({@code deposit_action} сброшен), попытка не считается (L8). Кончились — отметка «нужен человек».
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            update Reservation r set r.depositActionAttempts = r.depositActionAttempts + 1,
              r.depositActionFailedAt = case when r.depositActionAttempts + 1 >= :max or :giveUp = true
                                             then :now else r.depositActionFailedAt end,
              r.version = r.version + 1
            where r.id = :id and r.depositAction is not null and r.depositActionFailedAt is null""")
    int countDepositAttempt(Long id, int max, boolean giveUp, OffsetDateTime now);

    /** То же для отмены предзаказа. */
    @Modifying(clearAutomatically = true)
    @Query("""
            update Reservation r set r.preorderCancelAttempts = r.preorderCancelAttempts + 1,
              r.preorderCancelFailedAt = case when r.preorderCancelAttempts + 1 >= :max or :giveUp = true
                                              then :now else r.preorderCancelFailedAt end,
              r.version = r.version + 1
            where r.id = :id and r.preorderCancelPending = true and r.preorderCancelFailedAt is null""")
    int countPreorderCancelAttempt(Long id, int max, boolean giveUp, OffsetDateTime now);

    /** Предзаказ отменён (или его нет): снять флаг. */
    @Modifying(clearAutomatically = true)
    @Query("""
            update Reservation r set r.preorderCancelPending = false, r.version = r.version + 1
            where r.id = :id and r.preorderCancelPending = true""")
    int preorderCancelDone(Long id);

    /** Брони с невыполненным действием по депозиту (order не ответил) — для повтора планировщиком. */
    @Query("select r.id from Reservation r where r.depositAction is not null and r.depositActionFailedAt is null")
    List<Long> idsWithDepositAction();
}
