package kg.foodcity.core.booking;

import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.booking.client.OrderClient;
import kg.foodcity.core.hall.Hall;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.table.DiningTable;
import kg.foodcity.core.table.DiningTableRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Общая основа тестов брони: настоящий PostgreSQL (EXCLUDE, btree_gist), order-service подменён mock-ом.
 * БД общая со всеми тестами, поэтому брони, столы и зоны чистим и до, и после теста — чужие setUp удаляют столы
 * и залы и упали бы на внешних ключах броней.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
abstract class BookingTestBase {

    @Autowired
    MockMvc mvc;

    @Autowired
    ReservationRepository reservationRepository;

    @Autowired
    ZoneRepository zoneRepository;

    @Autowired
    DiningTableRepository tableRepository;

    @Autowired
    HallRepository hallRepository;

    @MockitoBean
    OrderClient orderClient;

    Long hallId;

    @BeforeEach
    void cleanAndCreateHall() {
        clean();
        hallId = saveHall(2, true);
    }

    @AfterEach
    void cleanAfter() {
        clean();
    }

    private void clean() {
        reservationRepository.deleteAll();
        tableRepository.deleteAll();
        zoneRepository.deleteAll();
        hallRepository.deleteAll();
    }

    Long saveHall(int floor, boolean bookable) {
        Hall hall = new Hall();
        hall.setNameKg(floor + "-кабат");
        hall.setNameRu(floor + " этаж");
        hall.setFloor((short) floor);
        hall.setBookable(bookable);
        return hallRepository.save(hall).getId();
    }

    DiningTable saveTable(Long hall, String number, int capacity, Long zoneId) {
        DiningTable table = new DiningTable();
        table.setHallId(hall);
        table.setNumber(number);
        table.setCapacity(capacity);
        table.setBookable(true);
        table.setZoneId(zoneId);
        table.setQrToken(("tok" + number + "x".repeat(32)).substring(0, 32));
        return tableRepository.save(table);
    }

    Zone saveZone(Long hall, int capacity) {
        Zone zone = new Zone();
        zone.setHallId(hall);
        zone.setNameKg("Банкет");
        zone.setNameRu("Банкет");
        zone.setCapacity(capacity);
        return zoneRepository.save(zone);
    }
}
