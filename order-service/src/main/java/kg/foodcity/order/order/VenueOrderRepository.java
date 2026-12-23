package kg.foodcity.order.order;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface VenueOrderRepository extends JpaRepository<VenueOrder, Long> {

    /** id заказа без загрузки подзаказа: подзаказ читаем только после блокировки заказа. */
    @Query("select v.order.id from VenueOrder v where v.id = :id")
    Optional<Long> findOrderIdById(Long id);
}
