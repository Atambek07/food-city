package kg.foodcity.core.table;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Доступ к таблице {@code dining_table}. SQL пишет Spring Data по имени метода. */
public interface DiningTableRepository extends JpaRepository<DiningTable, Long> {

    /** Все столы: по залам, внутри зала — по номеру. */
    List<DiningTable> findAllByOrderByHallIdAscNumberAsc();

    /** Столы одного зала ({@code GET /api/admin/tables?hallId=}). */
    List<DiningTable> findAllByHallIdOrderByNumberAsc(Long hallId);

    /** Гость отсканировал QR: стол по секретному токену. */
    Optional<DiningTable> findByQrToken(String qrToken);

    /** Официант вводит номер стола своего зала ({@code GET /api/waiter/tables?number=}). */
    Optional<DiningTable> findByHallIdAndNumber(Long hallId, String number);

    /** Есть ли в зале хоть один стол: такой зал удалять нельзя. */
    boolean existsByHallId(Long hallId);

    /** Столы зон (ответ API зон и подбор свободных). */
    List<DiningTable> findAllByZoneIdIn(java.util.Collection<Long> zoneIds);

    /** В зоне есть столы: такую зону удалять нельзя. */
    boolean existsByZoneId(Long zoneId);

    /** Номер уже занят в этом зале (создание стола). */
    boolean existsByHallIdAndNumber(Long hallId, String number);

    /** Номер занят другим столом этого зала (изменение стола: сам себе не мешает). */
    boolean existsByHallIdAndNumberAndIdNot(Long hallId, String number, Long id);
}
