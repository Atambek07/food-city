package kg.foodcity.core.venue;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Доступ к таблице {@code venue_hours}. Вызывают только сервисы пакета venue. */
public interface VenueHoursRepository extends JpaRepository<VenueHours, Long> {

    /** Неделя одной точки по порядку дней (пн → вс). */
    List<VenueHours> findByVenueIdOrderByDayOfWeekAsc(Long venueId);

    /** Часы сразу нескольких точек одним запросом — для списка точек, без запроса на каждую точку. */
    List<VenueHours> findByVenueIdInOrderByVenueIdAscDayOfWeekAsc(Collection<Long> venueIds);

    /**
     * Удалить неделю точки перед записью новой (полная замена). Отдельный DELETE выполняется сразу: если удалять
     * entity по одной, Hibernate при сохранении сначала вставит новые строки и упрётся в UNIQUE (venue_id, day_of_week).
     */
    @Modifying
    @Query("DELETE FROM VenueHours h WHERE h.venueId = :venueId")
    void deleteByVenueId(@Param("venueId") Long venueId);
}
