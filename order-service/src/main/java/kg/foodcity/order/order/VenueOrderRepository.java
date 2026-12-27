package kg.foodcity.order.order;

import java.time.LocalDate;
import java.time.OffsetDateTime;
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

    /** Экран кухни (ТЗ v1.0 §6.6): «Срочно» сверху, затем по курсу, затем старые сверху. */
    @Query("""
            select v from VenueOrder v join fetch v.order o
            where v.venueId = :venueId and v.status in :statuses
            order by v.rush desc, v.course, o.createdAt, v.id""")
    List<VenueOrder> findForKitchen(Long venueId, Collection<VenueOrderStatus> statuses);

    /**
     * Выданные или отменённые с {@code since} (начало рабочего дня) — по времени перехода в журнале статусов,
     * иначе список растёт бесконечно.
     */
    @Query("""
            select v from VenueOrder v join fetch v.order o
            where v.venueId = :venueId and v.status = :status
              and exists (select h.id from StatusHistory h where h.venueOrderId = v.id
                          and h.toStatus = :statusName and h.changedAt >= :since)
            order by o.createdAt, v.id""")
    List<VenueOrder> findForKitchenSince(Long venueId, VenueOrderStatus status, String statusName,
            OffsetDateTime since);

    /** Зал заказа подзаказа без загрузки (0 — не за столом): официант проверяет «свой зал» до «Подано». */
    @Query("select coalesce(v.order.hallId, 0) from VenueOrder v where v.id = :id")
    Optional<Long> findHallIdById(Long id);

    /**
     * Телефон официанта: готовые подзаказы зала, которые нужно принести к столу. «Заберу сам» сюда не попадает
     * (решение AT-00 №14), первыми — те, что готовы раньше.
     */
    @Query("""
            select v from VenueOrder v join fetch v.order o
            where o.hallId = :hallId and o.serveToTable = true
              and v.status = kg.foodcity.order.order.VenueOrderStatus.READY
            order by v.readyAt, v.id""")
    List<VenueOrder> findReadyToServe(Long hallId);

    /** «Зал» (R6): свежие подзаказы зала в этих статусах — для предупреждений о задержке. */
    @Query("""
            select v from VenueOrder v join fetch v.order o
            where o.hallId = :hallId and v.status in :statuses and o.createdAt >= :since""")
    List<VenueOrder> findInHall(Long hallId, Collection<VenueOrderStatus> statuses, OffsetDateTime since);

    /** Табло: живые подзаказы рабочего дня, кроме доставки (её забирает курьер). */
    @Query("""
            select v from VenueOrder v join fetch v.order o
            where o.businessDate = :businessDate
              and o.type <> kg.foodcity.order.order.OrderType.DELIVERY
              and v.status in (kg.foodcity.order.order.VenueOrderStatus.NEW,
                               kg.foodcity.order.order.VenueOrderStatus.COOKING,
                               kg.foodcity.order.order.VenueOrderStatus.READY)
            order by o.number, v.id""")
    List<VenueOrder> findForBoard(LocalDate businessDate);

    /**
     * Предзаказы, которым пора на кухню (ТЗ С3, решение AT-00 №26): {@code SCHEDULED} и
     * «время заказа − время готовки подзаказа» уже наступило. У каждой точки своё время готовки.
     */
    @Query(value = """
            select v.id from venue_order v join orders o on o.id = v.order_id
            where v.status = 'SCHEDULED' and o.scheduled_at is not null
              and o.scheduled_at - make_interval(mins => v.prep_minutes) <= :now
            order by o.scheduled_at, v.id""", nativeQuery = true)
    List<Long> findDuePreorderIds(OffsetDateTime now);
}
