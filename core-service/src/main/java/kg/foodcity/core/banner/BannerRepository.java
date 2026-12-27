package kg.foodcity.core.banner;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Доступ к таблице {@code banner}. Вызывает только {@link BannerService}. */
public interface BannerRepository extends JpaRepository<Banner, Long> {

    /** Порядок как на главной: по {@code sort_order}, при равенстве — по id, чтобы список не «прыгал». */
    List<Banner> findAllByOrderBySortOrderAscIdAsc();
}
