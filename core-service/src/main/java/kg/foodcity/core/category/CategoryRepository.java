package kg.foodcity.core.category;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Доступ к таблице {@code category}. SQL пишет Spring Data по имени метода. */
public interface CategoryRepository extends JpaRepository<Category, Long> {

    /** Категории одной точки в порядке меню; при равном sort_order — по id, чтобы список не «прыгал». */
    List<Category> findAllByVenueIdOrderBySortOrderAscIdAsc(Long venueId);
}
