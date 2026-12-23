package kg.foodcity.core.hall;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Доступ к таблице {@code hall}. SQL пишет Spring Data по имени метода. */
public interface HallRepository extends JpaRepository<Hall, Long> {

    /** Залы по этажам снизу вверх; при равенстве — по id, чтобы список не «прыгал». */
    List<Hall> findAllByOrderByFloorAscIdAsc();
}
