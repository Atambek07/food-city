package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.order.client.CoreClient;
import kg.foodcity.order.staffrequest.HandoverExpiryScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** R6 (ТЗ v1.0 §6.7): «Зал» администратора — столы, предупреждения по порогам, переназначение, поручения. */
class FloorApiTest extends OrderApiTestBase {

    private static final String ADMIN = TestJwt.access("1", "ADMIN", Map.of("name", "Админ"));
    private static final String AIGUL = TestJwt.access("7", "WAITER", Map.of("hallId", 1L, "name", "Айгуль"));
    private static final String BEK = TestJwt.access("60", "WAITER", Map.of("hallId", 1L, "name", "Бек"));
    private static final String FLOOR = "/api/admin/floor?hallId=1";

    @Autowired
    HandoverExpiryScheduler expiry;

    @BeforeEach
    void table107() {
        when(coreClient.table(any())).thenReturn(new CoreClient.TablePublic(7L, "1-07", 4, new CoreClient.HallRef(1L)));
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), table(1)));
        jdbc.update("UPDATE staff_shift SET user_name = CASE user_id WHEN 7 THEN 'Айгуль' ELSE 'Бек' END");
    }

    @Test
    void floorShowsTablesAndAlertsAppearAndDisappearWithTheProblem() throws Exception {
        long visit = openTable();
        as(ADMIN, get(FLOOR))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tables", hasSize(1)))
                .andExpect(jsonPath("$.tables[0].visit.tableNumber").value("1-07"))
                .andExpect(jsonPath("$.tables[0].waiterName").value("Айгуль"))
                .andExpect(jsonPath("$.waiters", hasSize(2)))
                .andExpect(jsonPath("$.alerts", hasSize(0)));
        as(AIGUL, get(FLOOR)).andExpect(status().isForbidden());

        // гости сидят без заказа дольше порога (PT10M ⚠)
        jdbc.update("UPDATE table_visit SET opened_at = now() - interval '11 minutes' WHERE id = ?", visit);
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.alerts[0].type").value("NO_ORDER"))
                .andExpect(jsonPath("$.alerts[0].who").value("Айгуль"));

        // заказ: готовка просрочена → ORDER_LATE; уже продлевали → эскалация кухни; готово и не несут → READY_WAITING
        as(AIGUL, post("/api/orders").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(CreateOrderApiTest.dineIn("CASH", "+996555300901")))
                .andExpect(status().isCreated());
        jdbc.update("UPDATE venue_order SET status = 'COOKING', accepted_at = now() - interval '30 minutes', eta_minutes = 10");
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.alerts", hasSize(1)))
                .andExpect(jsonPath("$.alerts[0].type").value("ORDER_LATE"))
                .andExpect(jsonPath("$.alerts[0].tableNumber").value("1-07"))
                .andExpect(jsonPath("$.alerts[0].minutes").value(20));
        jdbc.update("UPDATE venue_order SET delayed_at = now() - interval '25 minutes', eta_reason = 'нет газа'");
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.alerts[0].type").value("KITCHEN_ESCALATION"))
                .andExpect(jsonPath("$.alerts[0].severity").value("CRITICAL"));
        jdbc.update("UPDATE venue_order SET status = 'READY', ready_at = now() - interval '6 minutes'");
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.alerts[0].type").value("READY_WAITING"));
        jdbc.update("UPDATE venue_order SET status = 'HANDED_OVER', handed_at = now()");

        // счёт попросили и ждут дольше порога (PT5M ⚠)
        jdbc.update("UPDATE table_visit SET status = 'BILL_REQUESTED', bill_requested_at = now() - interval '6 minutes'"
                + " WHERE id = ?", visit);
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.alerts", hasSize(1)))
                .andExpect(jsonPath("$.alerts[0].type").value("BILL_WAITING"));

        // вызов администратора: критичный — первым; администратор закрывает — предупреждение уходит
        long call = idOf(as(AIGUL, json(post("/api/staff/requests"), "{\"type\":\"URGENT\",\"text\":\"гость недоволен\"}"))
                .andExpect(status().isCreated()));
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.alerts", hasSize(2)))
                .andExpect(jsonPath("$.alerts[0].type").value("STAFF_CALL"))
                .andExpect(jsonPath("$.alerts[0].severity").value("CRITICAL"))
                .andExpect(jsonPath("$.alerts[0].text").value("гость недоволен"));
        as(ADMIN, post("/api/admin/requests/" + call + "/done")).andExpect(jsonPath("$.status").value("DONE"));
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.alerts", hasSize(1)));

        // перегрузка официанта: порог 0 столов
        jdbc.update("UPDATE setting SET value = '0' WHERE key = 'alert.waiter_max_tables'");
        try {
            as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.alerts[?(@.type == 'WAITER_OVERLOADED')].who").value("Айгуль"));
        } finally {
            jdbc.update("UPDATE setting SET value = '8' WHERE key = 'alert.waiter_max_tables'");
        }
    }

    @Test
    void adminReassignsTableAtOnceAndExpiredHandoverIsCritical() throws Exception {
        long visit = openTable();
        long handover = idOf(as(AIGUL, json(post("/api/staff/requests"),
                "{\"type\":\"HANDOVER\",\"visitId\":" + visit + ",\"toUserId\":60}")));
        jdbc.update("UPDATE staff_request SET created_at = now() - interval '11 minutes' WHERE id = ?", handover);
        expiry.expireOverdue();
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.alerts[0].type").value("HANDOVER_EXPIRED"))
                .andExpect(jsonPath("$.alerts[0].severity").value("CRITICAL"))
                .andExpect(jsonPath("$.alerts[0].who").value("Айгуль"));

        as(ADMIN, json(post("/api/admin/visits/" + visit + "/waiter"), "{\"waiterId\":60}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.waiterName").value("Бек"));
        assertThat(jdbc.queryForObject("SELECT waiter_id FROM table_visit WHERE id = ?", Long.class, visit)).isEqualTo(60L);
        assertThat(jdbc.queryForObject("SELECT details ->> 'byAdmin' FROM audit_log WHERE action = 'VISIT_HANDOVER'"
                + " AND entity_id = ? ORDER BY id DESC LIMIT 1", String.class, String.valueOf(visit))).isEqualTo("1");
        // стол уже у Бека — предупреждение о просроченной передаче снято
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.alerts", hasSize(0)));
        as(ADMIN, json(post("/api/admin/visits/" + visit + "/waiter"), "{\"waiterId\":60}")).andExpect(status().isConflict());
        as(ADMIN, json(post("/api/admin/visits/" + visit + "/waiter"), "{\"waiterId\":999}")).andExpect(status().isConflict());
        as(ADMIN, json(post("/api/admin/visits/" + visit + "/waiter"), "{}")).andExpect(status().isBadRequest());
        as(BEK, json(post("/api/admin/visits/" + visit + "/waiter"), "{\"waiterId\":7}")).andExpect(status().isForbidden());
    }

    @Test
    void taskIsAcceptedThenDoneAndOverdueTaskRaisesAlert() throws Exception {
        long visit = openTable();
        long task = idOf(as(ADMIN, json(post("/api/admin/tasks"),
                "{\"toUserId\":60,\"visitId\":" + visit + ",\"text\":\" подготовить стол к брони 19:00 \",\"dueMinutes\":5}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("TASK"))
                .andExpect(jsonPath("$.toName").value("Бек"))
                .andExpect(jsonPath("$.text").value("подготовить стол к брони 19:00"))
                .andExpect(jsonPath("$.dueAt").isNotEmpty()));
        as(BEK, get("/api/staff/requests")).andExpect(jsonPath("$[0].id").value(task))
                .andExpect(jsonPath("$[0].forMe").value(true))
                .andExpect(jsonPath("$[0].fromName").value("Админ"));
        as(AIGUL, post("/api/staff/requests/" + task + "/accept")).andExpect(status().isForbidden());
        as(BEK, post("/api/staff/requests/" + task + "/accept")).andExpect(jsonPath("$.status").value("ACCEPTED"));
        // принятое поручение остаётся в работе и сверху списка
        as(BEK, get("/api/staff/requests")).andExpect(jsonPath("$[0].status").value("ACCEPTED"));
        as(BEK, post("/api/staff/requests/" + task + "/done")).andExpect(jsonPath("$.status").value("DONE"));
        as(BEK, post("/api/staff/requests/" + task + "/done")).andExpect(status().isConflict());

        long late = idOf(as(ADMIN, json(post("/api/admin/tasks"), "{\"toUserId\":7,\"text\":\"протереть меню\"}"))
                .andExpect(status().isCreated()));
        jdbc.update("UPDATE staff_request SET due_at = now() - interval '3 minutes' WHERE id = ?", late);
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.alerts[0].type").value("TASK_OVERDUE"))
                .andExpect(jsonPath("$.alerts[0].who").value("Айгуль"))
                .andExpect(jsonPath("$.requests[?(@.id == " + late + ")].status").value("OPEN"));
        as(ADMIN, post("/api/admin/requests/" + late + "/cancel")).andExpect(jsonPath("$.status").value("DECLINED"));
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.alerts", hasSize(0)));

        as(ADMIN, json(post("/api/admin/tasks"), "{\"toUserId\":999,\"text\":\"x\"}")).andExpect(status().isConflict());
        as(ADMIN, json(post("/api/admin/tasks"), "{\"toUserId\":60,\"text\":\"  \"}")).andExpect(status().isBadRequest());
        as(ADMIN, json(post("/api/admin/tasks"), "{\"toUserId\":60,\"text\":\"x\",\"dueMinutes\":0}"))
                .andExpect(status().isBadRequest());
        as(BEK, json(post("/api/admin/tasks"), "{\"toUserId\":7,\"text\":\"x\"}")).andExpect(status().isForbidden());
    }

    @Test
    void cookAndCashierGetTasksAndBreakCoverIsShown() throws Exception {
        String cook = TestJwt.access("80", "COOK", Map.of("venueId", 3L, "name", "Повар Нурлан"));
        String cashier = TestJwt.access("81", "CASHIER", Map.of("name", "Кассир Жылдыз"));
        as(cook, post("/api/staff/shifts/start")).andExpect(status().isOk());
        as(cashier, post("/api/staff/shifts/start")).andExpect(status().isOk());
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.staff", hasSize(2)))
                .andExpect(jsonPath("$.staff[?(@.userId == 80)].role").value("COOK"))
                .andExpect(jsonPath("$.staff[?(@.userId == 81)].name").value("Кассир Жылдыз"));

        // у смены повара нет зала: поручение берёт зал «Зала», иначе админ его не увидит
        long task = idOf(as(ADMIN, json(post("/api/admin/tasks"), "{\"toUserId\":80,\"text\":\"плов на 1-07 первым\",\"hallId\":1}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.toName").value("Повар Нурлан")));
        as(cook, get("/api/staff/requests")).andExpect(jsonPath("$[0].id").value(task))
                .andExpect(jsonPath("$[0].forMe").value(true));
        as(cook, post("/api/staff/requests/" + task + "/accept")).andExpect(jsonPath("$.status").value("ACCEPTED"));
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.requests[?(@.id == " + task + ")].status").value("ACCEPTED"));
        // поручение по столу — зал стола
        long visit = openTable();
        long byTable = idOf(as(ADMIN, json(post("/api/admin/tasks"), "{\"toUserId\":81,\"visitId\":" + visit + ",\"text\":\"чек\"}"))
                .andExpect(status().isCreated()));
        assertThat(jdbc.queryForObject("SELECT hall_id FROM staff_request WHERE id = ?", Long.class, byTable)).isEqualTo(1L);

        // Айгуль на перерыве, подменяет Бек — админ видит, к кому идти
        as(AIGUL, json(post("/api/staff/shifts/break/start"), "{\"substituteUserId\":60}")).andExpect(status().isOk());
        as(ADMIN, get(FLOOR)).andExpect(jsonPath("$.waiters[?(@.userId == 7)].status").value("ON_BREAK"))
                .andExpect(jsonPath("$.waiters[?(@.userId == 7)].coverName").value("Бек"))
                .andExpect(jsonPath("$.waiters[?(@.userId == 60)].coverName").value(org.hamcrest.Matchers.contains((Object) null)));
    }

    @Test
    void floorAdminWorksOnlyWithOwnHall() throws Exception {
        String own = TestJwt.access("90", "FLOOR_ADMIN", Map.of("hallId", 1L, "name", "Админ 1 этажа"));
        String other = TestJwt.access("91", "FLOOR_ADMIN", Map.of("hallId", 2L, "name", "Админ 2 этажа"));
        long visit = openTable();

        as(own, get(FLOOR)).andExpect(status().isOk()).andExpect(jsonPath("$.tables", hasSize(1)));
        as(own, get("/api/admin/floor?hallId=2")).andExpect(status().isForbidden());
        long task = idOf(as(own, json(post("/api/admin/tasks"), "{\"toUserId\":60,\"text\":\"протереть стол\",\"hallId\":1}"))
                .andExpect(status().isCreated()));
        as(own, json(post("/api/admin/visits/" + visit + "/waiter"), "{\"waiterId\":60}")).andExpect(status().isOk());

        // чужой этаж: ни увидеть, ни переназначить, ни поручить официанту, ни закрыть поручение
        as(other, get(FLOOR)).andExpect(status().isForbidden());
        as(other, json(post("/api/admin/visits/" + visit + "/waiter"), "{\"waiterId\":7}")).andExpect(status().isForbidden());
        as(other, json(post("/api/admin/tasks"), "{\"toUserId\":7,\"text\":\"x\",\"hallId\":2}")).andExpect(status().isForbidden());
        as(other, post("/api/admin/requests/" + task + "/cancel")).andExpect(status().isForbidden());
        as(own, post("/api/admin/requests/" + task + "/cancel")).andExpect(jsonPath("$.status").value("DECLINED"));

        // остальное /api/admin — только общему админу
        as(own, get("/api/admin/couriers")).andExpect(status().isForbidden());
    }

    private long openTable() throws Exception {
        return idOf(as(AIGUL, json(post("/api/visits"), "{\"tableQrToken\":\"qr-1-07\",\"guests\":2}"))
                .andExpect(status().isCreated()), "$.visit.id");
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static long idOf(ResultActions result) throws Exception {
        return idOf(result, "$.id");
    }

    private static long idOf(ResultActions result, String path) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), path)).longValue();
    }
}
