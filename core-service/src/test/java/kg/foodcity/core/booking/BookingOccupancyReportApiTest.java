package kg.foodcity.core.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

/**
 * Заполняемость брони по этажам (ТЗ §6.13, AT-14b-analytics): брони, которые состоялись или держали стол
 * (CONFIRMED, SEATED, COMPLETED, NO_SHOW), по дате начала в Бишкеке. Отменённые и неподтверждённые не входят.
 */
class BookingOccupancyReportApiTest extends BookingTestBase {

    private static final String URL = "/api/admin/reports/booking-occupancy?from=2025-01-10&to=2025-01-10";

    @Autowired
    ObjectMapper objectMapper;

    record Table(List<String> columns, List<List<String>> rows) {
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void countsRealBookingsPerFloor() throws Exception {
        saveHall(3, true);
        Long table = saveTable(hallId, "2-01", 4, null).getId();
        save(table, "12:00", "14:00", ReservationStatus.COMPLETED, "+996555000001");
        save(table, "15:00", "17:00", ReservationStatus.NO_SHOW, "+996555000002");
        save(table, "19:00", "21:00", ReservationStatus.CONFIRMED, "+996555000003");
        save(table, "21:00", "22:00", ReservationStatus.CANCELLED, "+996555000004");
        save(table, "22:00", "23:00", ReservationStatus.PENDING, "+996555000005");
        save(table, "2025-01-11T12:00:00+06:00", "2025-01-11T14:00:00+06:00", ReservationStatus.COMPLETED,
                "+996555000006");

        String json = mvc.perform(get(URL)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        Table report = objectMapper.readValue(json, Table.class);

        assertThat(report.columns()).containsExactly("floor", "hall", "reservations", "guests", "hours", "noShows");
        assertThat(report.rows()).containsExactly(
                List.of("2", "2 этаж", "3", "6", "6.0", "1"),
                List.of("3", "3 этаж", "0", "0", "0.0", "0"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void csvAndBadPeriod() throws Exception {
        String csv = mvc.perform(get(URL).accept("text/csv")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).startsWith("﻿floor,hall,reservations,guests,hours,noShows\r\n2,2 этаж,0,0,0.0,0\r\n");
        mvc.perform(get("/api/admin/reports/booking-occupancy?from=2025-02-01&to=2025-01-01"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "CASHIER")
    void onlyAdmin() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isForbidden());
    }

    private void save(Long table, String from, String to, ReservationStatus status, String phone) {
        saveReservation(table, null, at(from), at(to), status, phone);
    }

    private static OffsetDateTime at(String time) {
        return time.length() == 5 ? OffsetDateTime.parse("2025-01-10T" + time + ":00+06:00") : OffsetDateTime.parse(time);
    }
}
