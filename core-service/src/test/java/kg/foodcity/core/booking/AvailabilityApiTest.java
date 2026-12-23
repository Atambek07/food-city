package kg.foodcity.core.booking;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kg.foodcity.core.table.DiningTable;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** Подбор свободных: вместимость, занятость по пересечению [начало, конец), зоны и их столы, флаги брони. */
class AvailabilityApiTest extends BookingTestBase {

    @Test
    void filtersByCapacityOverlapZoneAndFlags() throws Exception {
        DiningTable free = saveTable(hallId, "2-01", 4, null);
        saveTable(hallId, "2-02", 2, null);                       // мал для 3 гостей
        DiningTable busy = saveTable(hallId, "2-03", 4, null);
        DiningTable before = saveTable(hallId, "2-04", 4, null);
        Zone zone = saveZone(hallId, 12);
        DiningTable inZone = saveTable(hallId, "2-05", 6, zone.getId());
        Long closedHall = saveHall(1, false);
        saveTable(closedHall, "1-01", 4, null);                   // зал не бронируется
        DiningTable off = saveTable(hallId, "2-06", 4, null);
        off.setBookable(false);
        tableRepository.save(off);

        saveReservation(busy.getId(), null, tomorrowAt(18), tomorrowAt(20), ReservationStatus.CONFIRMED, "+996555000001");
        // закончилась ровно к началу — [16, 19) и [19, 21) не пересекаются
        saveReservation(before.getId(), null, tomorrowAt(16), tomorrowAt(19), ReservationStatus.PENDING, "+996555000002");
        // отменённая бронь место не держит
        saveReservation(free.getId(), null, tomorrowAt(19), tomorrowAt(21), ReservationStatus.CANCELLED, "+996555000003");

        availability(3)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startsAt").value(TOMORROW + "T19:00:00+06:00"))
                .andExpect(jsonPath("$.endsAt").value(TOMORROW + "T21:00:00+06:00"))
                .andExpect(jsonPath("$.tables[*].number", containsInAnyOrder("2-01", "2-04", "2-05")))
                .andExpect(jsonPath("$.tables[0].qrToken").doesNotExist())
                .andExpect(jsonPath("$.zones", hasSize(1)))
                .andExpect(jsonPath("$.zones[0].tableIds[0]").value(inZone.getId()));

        // стол зоны забронирован → зона целиком занята, а бронь зоны занимает её столы
        saveReservation(inZone.getId(), null, tomorrowAt(20), tomorrowAt(22), ReservationStatus.AWAITING_DEPOSIT,
                "+996555000004");
        availability(3).andExpect(jsonPath("$.zones", hasSize(0)));
        reservationRepository.deleteAll();
        saveReservation(null, zone.getId(), tomorrowAt(19), tomorrowAt(20), ReservationStatus.PENDING, "+996555000005");
        availability(3).andExpect(jsonPath("$.tables[*].number", containsInAnyOrder("2-01", "2-03", "2-04")));
    }

    @Test
    void rejectsTimeOutsideSettings() throws Exception {
        mvc.perform(get("/api/booking/availability").param("date", TOMORROW.toString()).param("time", "19:00")
                .param("guests", "2").param("duration", "7")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/booking/availability").param("date", TOMORROW.plusDays(40).toString())
                .param("time", "19:00").param("guests", "2")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/booking/availability").param("date", TOMORROW.minusDays(2).toString())
                .param("time", "19:00").param("guests", "2")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/booking/availability").param("date", TOMORROW.toString()).param("time", "19:00")
                .param("guests", "0")).andExpect(status().isBadRequest());
    }

    private ResultActions availability(int guests) throws Exception {
        return mvc.perform(get("/api/booking/availability").param("date", TOMORROW.toString()).param("time", "19:00")
                .param("guests", String.valueOf(guests)));
    }
}
