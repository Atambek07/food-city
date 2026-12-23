package kg.foodcity.order.order;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface VenueOrderRepository extends JpaRepository<VenueOrder, Long> {

    /** id заказа без загрузки подзаказа: подзаказ читаем только после блокировки заказа. */
    @Query("select v.order.id from VenueOrder v where v.id = :id")
    Optional<Long> findOrderIdById(Long id);

    /** Точка подзаказа без его загрузки: кухня проверяет владение до перехода (точка у подзаказа не меняется). */
    @Query("select v.venueId from VenueOrder v where v.id = :id")
    Optional<Long> findVenueIdById(Long id);

    /** Экран кухни: подзаказы точки в статусах, старые сверху. */
    @Query("""
            select v from VenueOrder v join fetch v.order o
            where v.venueId = :venueId and v.status in :statuses
            order by o.createdAt, v.id""")
    List<VenueOrder> findForKitchen(Long venueId, Collection<VenueOrderStatus> statuses);

    /** То же за один рабочий день — для выданных и отменённых, иначе список растёт бесконечно. */
    @Query("""
            select v from VenueOrder v join fetch v.order o
            where v.venueId = :venueId and v.status = :status and o.businessDate = :day
            order by o.createdAt, v.id""")
    List<VenueOrder> findForKitchenOnDay(Long venueId, VenueOrderStatus status, LocalDate day);
}
