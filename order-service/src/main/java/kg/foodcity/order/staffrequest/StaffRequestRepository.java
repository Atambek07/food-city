package kg.foodcity.order.staffrequest;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface StaffRequestRepository extends JpaRepository<StaffRequest, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from StaffRequest r where r.id = :id")
    Optional<StaffRequest> findForUpdate(Long id);

    /** Мои за период: от меня, мне лично или всем в моём зале. Открытые сверху, новые выше. */
    @Query("""
            select r from StaffRequest r
            where r.createdAt >= :since
              and (r.fromUserId = :me or r.toUserId = :me or (r.toUserId is null and r.hallId = :hallId))
            order by case when r.status = kg.foodcity.order.staffrequest.StaffRequest.Status.OPEN
                            or (r.type = kg.foodcity.order.staffrequest.StaffRequest.Type.TASK
                                and r.status = kg.foodcity.order.staffrequest.StaffRequest.Status.ACCEPTED) then 0 else 1 end,
                     r.createdAt desc""")
    List<StaffRequest> findMine(Long me, Long hallId, OffsetDateTime since);

    @Query("""
            select r.id from StaffRequest r
            where r.type = kg.foodcity.order.staffrequest.StaffRequest.Type.HANDOVER
              and r.status = kg.foodcity.order.staffrequest.StaffRequest.Status.OPEN and r.createdAt < :before""")
    List<Long> findOverdueHandoverIds(OffsetDateTime before);

    /** R7: последнее обращение гостя этого типа к визиту — для повторного нажатия и паузы. */
    Optional<StaffRequest> findFirstByVisitIdAndTypeOrderByCreatedAtDesc(Long visitId, StaffRequest.Type type);

    /** R7: обращения гостя к визиту, новые выше. */
    @Query("""
            select r from StaffRequest r
            where r.visitId = :visitId and r.fromUserId is null
            order by r.createdAt desc""")
    List<StaffRequest> findGuestRequests(Long visitId);

    /** «Зал» (R6): запросы зала (и без зала) за период — живые и закрытые, новые выше. */
    @Query("""
            select r from StaffRequest r
            where r.createdAt >= :since and (r.hallId = :hallId or r.hallId is null)
            order by r.createdAt desc""")
    List<StaffRequest> findForFloor(Long hallId, OffsetDateTime since);
}
