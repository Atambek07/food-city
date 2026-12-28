package kg.foodcity.order.visit;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface TableVisitRepository extends JpaRepository<TableVisit, Long> {

    @Query("select v from TableVisit v where v.hallId = :hallId and v.tableNumber = :tableNumber"
            + " and v.status <> kg.foodcity.order.visit.VisitStatus.CLOSED")
    Optional<TableVisit> findActive(Long hallId, String tableNumber);

    /** R7: id визита по токену гостевой QR-сессии — сущность затем читается с блокировкой, со свежим состоянием. */
    @Query("select v.id from TableVisit v where v.publicToken = :publicToken")
    Optional<Long> findIdByPublicToken(String publicToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from TableVisit v where v.id = :id")
    Optional<TableVisit> findForUpdate(Long id);

    /** Где стол сейчас — без загрузки сущности: её первым читает {@link #findForUpdate}, со свежим состоянием. */
    interface Place {
        Long getHallId();

        String getTableNumber();
    }

    @Query("select v.hallId as hallId, v.tableNumber as tableNumber from TableVisit v where v.id = :id")
    Optional<Place> findPlace(Long id);

    @Query("select v from TableVisit v where v.hallId = :hallId and v.status <> kg.foodcity.order.visit.VisitStatus.CLOSED"
            + " order by v.openedAt")
    List<TableVisit> findActiveInHall(Long hallId);

    @Query("select count(v) from TableVisit v where v.waiterId = :waiterId"
            + " and v.status <> kg.foodcity.order.visit.VisitStatus.CLOSED")
    long countOpenByWaiter(Long waiterId);
}
