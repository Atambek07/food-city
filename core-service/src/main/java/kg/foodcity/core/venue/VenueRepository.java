package kg.foodcity.core.venue;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Доступ к таблице {@code venue}. SQL пишет Spring Data по имени метода. Вызывает только {@link VenueService}. */
public interface VenueRepository extends JpaRepository<Venue, Long> {

    /** Порядок как на главной: сначала по {@code sort_order}, при равенстве — по id, чтобы список не «прыгал». */
    List<Venue> findAllByOrderBySortOrderAscIdAsc();

    boolean existsBySlug(String slug);

    /** Точка по адресу из URL ({@code /api/venues/kese/menu}); slug уникален (UNIQUE в V1). */
    Optional<Venue> findBySlug(String slug);
}
