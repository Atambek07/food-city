package kg.foodcity.core.booking;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;

/** Зоны: CRUD админа, столы зоны через zoneId стола, запрет удаления зоны со столами и зала с зонами. */
@WithMockUser(roles = "ADMIN")
class ZoneApiTest extends BookingTestBase {

    @Test
    void crudAndTableMembership() throws Exception {
        String created = mvc.perform(post("/api/admin/zones").contentType(MediaType.APPLICATION_JSON).content("""
                        {"hallId": %d, "name": {"kg": "Банкет", "ru": "Банкет"}, "capacity": 24}""".formatted(hallId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.capacity").value(24))
                .andExpect(jsonPath("$.tableIds", hasSize(0)))
                .andReturn().getResponse().getContentAsString();
        int zoneId = JsonPath.read(created, "$.id");

        // стол включается в зону через zoneId стола (поле BK-03 теперь сохраняется)
        mvc.perform(post("/api/admin/tables").contentType(MediaType.APPLICATION_JSON).content("""
                        {"hallId": %d, "number": "2-01", "capacity": 4, "zoneId": %d}""".formatted(hallId, zoneId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.zoneId").value(zoneId));
        mvc.perform(get("/api/admin/zones/{id}", zoneId)).andExpect(jsonPath("$.tableIds", hasSize(1)));
        mvc.perform(get("/api/admin/zones")).andExpect(jsonPath("$[*].id", contains(zoneId)));

        mvc.perform(put("/api/admin/zones/{id}", zoneId).contentType(MediaType.APPLICATION_JSON).content("""
                        {"hallId": %d, "name": {"kg": "Зал", "ru": "Зал"}, "capacity": 20}""".formatted(hallId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name.ru").value("Зал"));

        mvc.perform(delete("/api/admin/zones/{id}", zoneId)).andExpect(status().isConflict());
        mvc.perform(delete("/api/admin/halls/{id}", hallId)).andExpect(status().isConflict());

        tableRepository.deleteAll();
        mvc.perform(delete("/api/admin/zones/{id}", zoneId)).andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/zones/{id}", zoneId)).andExpect(status().isNotFound());
    }

    @Test
    void tableZoneMustBeInSameHall() throws Exception {
        Long otherHall = saveHall(3, true);
        Zone zone = saveZone(otherHall, 10);
        mvc.perform(post("/api/admin/tables").contentType(MediaType.APPLICATION_JSON).content("""
                        {"hallId": %d, "number": "2-01", "capacity": 4, "zoneId": %d}""".formatted(hallId, zone.getId())))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/tables").contentType(MediaType.APPLICATION_JSON).content("""
                        {"hallId": %d, "number": "2-01", "capacity": 4, "zoneId": 999999}""".formatted(hallId)))
                .andExpect(status().isBadRequest());
    }

    /** L1: зал и зону стола с активными бронями не меняем. */
    @Test
    void tableWithActiveBookingKeepsHallAndZone() throws Exception {
        Zone zone = saveZone(hallId, 10);
        var table = saveTable(hallId, "2-01", 4, null);
        saveReservation(table.getId(), null, tomorrowAt(19), tomorrowAt(21), ReservationStatus.PENDING,
                "+996555000001");
        mvc.perform(put("/api/admin/tables/{id}", table.getId()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"hallId": %d, "number": "2-01", "capacity": 4, "bookable": true, "zoneId": %d}"""
                        .formatted(hallId, zone.getId())))
                .andExpect(status().isConflict());
        // без смены зала и зоны — можно
        mvc.perform(put("/api/admin/tables/{id}", table.getId()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"hallId": %d, "number": "2-01", "capacity": 6, "bookable": true}""".formatted(hallId)))
                .andExpect(status().isOk());
    }

    /** L10: состав зоны с активной бронью не меняется — ни перенос стола в неё, ни новый стол. */
    @Test
    void zoneWithActiveBookingKeepsItsTables() throws Exception {
        Zone zone = saveZone(hallId, 10);
        var free = saveTable(hallId, "2-02", 4, null);
        saveReservation(null, zone.getId(), tomorrowAt(19), tomorrowAt(21), ReservationStatus.CONFIRMED,
                "+996555000001");
        mvc.perform(put("/api/admin/tables/{id}", free.getId()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"hallId": %d, "number": "2-02", "capacity": 4, "zoneId": %d}""".formatted(hallId, zone.getId())))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/admin/tables").contentType(MediaType.APPLICATION_JSON).content("""
                        {"hallId": %d, "number": "2-03", "capacity": 4, "zoneId": %d}""".formatted(hallId, zone.getId())))
                .andExpect(status().isConflict());
    }

    @Test
    void customerCannotManageZones() throws Exception {
        mvc.perform(get("/api/admin/zones").with(r -> {
            r.setRemoteUser(null);
            return r;
        }).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                .user("c").roles("CUSTOMER"))).andExpect(status().isForbidden());
    }
}
