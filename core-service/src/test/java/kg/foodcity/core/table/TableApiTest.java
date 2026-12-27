package kg.foodcity.core.table;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.sql.SQLException;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.hall.Hall;
import kg.foodcity.core.hall.HallRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * API-тест столов: HTTP → контроллер → сервис → настоящий PostgreSQL (Testcontainers) → JSON.
 * Проверяет контракт BK-03: qrToken от сервера, уникальность номера в зале, публичный вход по QR, доступ.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@WithMockUser(roles = "ADMIN")
class TableApiTest {

    private static final String URL = "/api/admin/tables";

    @Autowired
    MockMvc mvc;

    @Autowired
    DiningTableRepository tableRepository;

    @Autowired
    HallRepository hallRepository;

    @Autowired
    AppUserRepository userRepository;

    Long hall1;
    Long hall2;

    // Контейнер БД общий для всех тестов: чистим в порядке внешних ключей и создаём два зала
    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        tableRepository.deleteAll();
        hallRepository.deleteAll();
        hall1 = saveHall(1);
        hall2 = saveHall(2);
    }

    @Test
    void createdTableGetsServerQrTokenAndDefaults() throws Exception {
        create("""
                {"hallId": %d, "number": "1-07", "capacity": 4}
                """.formatted(hall1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.hallId").value(hall1))
                .andExpect(jsonPath("$.number").value("1-07"))
                .andExpect(jsonPath("$.capacity").value(4))
                .andExpect(jsonPath("$.qrToken").value(matchesPattern("[A-Za-z0-9_-]{32}")))
                .andExpect(jsonPath("$.bookable").value(false))
                .andExpect(jsonPath("$.active").value(true))
                // без зоны: поле есть, значение null (зоны — ZoneApiTest)
                .andExpect(jsonPath("$.zoneId").hasJsonPath())
                .andExpect(jsonPath("$.zoneId").value(nullValue()));
    }

    @Test
    void getUpdateListAndDeleteTable() throws Exception {
        String created = create(body(hall1, "1-07", 4)).andReturn().getResponse().getContentAsString();
        long id = idOf(created);
        String token = JsonPath.read(created, "$.qrToken");
        create(body(hall2, "2-01", 6)).andExpect(status().isCreated());

        mvc.perform(get(URL + "/{id}", id)).andExpect(status().isOk()).andExpect(jsonPath("$.qrToken").value(token));

        mvc.perform(put(URL + "/{id}", id).contentType(MediaType.APPLICATION_JSON).content("""
                        {"hallId": %d, "number": "1-08", "capacity": 2, "bookable": true, "active": false}
                        """.formatted(hall1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.number").value("1-08"))
                .andExpect(jsonPath("$.capacity").value(2))
                .andExpect(jsonPath("$.bookable").value(true))
                .andExpect(jsonPath("$.active").value(false))
                // QR уже напечатан: при изменении стола токен не меняется
                .andExpect(jsonPath("$.qrToken").value(token));

        mvc.perform(get(URL).param("hallId", hall1.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].number").value("1-08"));
        mvc.perform(get(URL)).andExpect(jsonPath("$", hasSize(2)));

        mvc.perform(delete(URL + "/{id}", id)).andExpect(status().isNoContent());
        mvc.perform(get(URL + "/{id}", id)).andExpect(status().isNotFound());
    }

    @Test
    void duplicateNumberInSameHallReturns409ButAnotherHallIsFine() throws Exception {
        create(body(hall1, "1-07", 4)).andExpect(status().isCreated());

        create(body(hall1, "1-07", 2))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/conflict"))
                .andExpect(jsonPath("$.detail").value("Стол с номером «1-07» уже есть в этом зале"));
        create(body(hall2, "1-07", 2)).andExpect(status().isCreated());
    }

    @Test
    void updateToNumberOfAnotherTableInSameHallReturns409() throws Exception {
        create(body(hall1, "1-01", 4)).andExpect(status().isCreated());
        long id = idOf(create(body(hall1, "1-02", 4)).andReturn().getResponse().getContentAsString());

        mvc.perform(put(URL + "/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body(hall1, "1-01", 4)))
                .andExpect(status().isConflict());
        // свой же номер — не дубль
        mvc.perform(put(URL + "/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body(hall1, "1-02", 8)))
                .andExpect(status().isOk());
    }

    /** Гонка двух запросов мимо проверки сервиса: дубль номера в зале ловит UNIQUE в БД (23505 → 409). */
    @Test
    void databaseRejectsDuplicateNumberInHall() {
        tableRepository.saveAndFlush(table(hall1, "1-07", "AbCdEfGhIjKlMnOpQrStUvWxYz000001"));

        assertThatThrownBy(() -> tableRepository.saveAndFlush(table(hall1, "1-07", "AbCdEfGhIjKlMnOpQrStUvWxYz000002")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .extracting(e -> ((SQLException) ((DataIntegrityViolationException) e).getMostSpecificCause())
                        .getSQLState())
                .isEqualTo("23505");
    }

    @Test
    void unknownHallReturns400() throws Exception {
        create(body(999_999L, "1-07", 4))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Зал с id 999999 не найден"));
    }

    @Test
    void invalidBodyReturns400WithFieldErrors() throws Exception {
        create("""
                {"number": "", "capacity": 0}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.errors[?(@.field == 'hallId')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'number')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'capacity')]").exists());

        create(body(hall1, "x".repeat(21), 4))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'number')]").exists());
    }

    @Test
    void unknownIdReturns404() throws Exception {
        mvc.perform(get(URL + "/{id}", 999_999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"));
        mvc.perform(put(URL + "/{id}", 999_999).contentType(MediaType.APPLICATION_JSON).content(body(hall1, "1-01", 4)))
                .andExpect(status().isNotFound());
        mvc.perform(delete(URL + "/{id}", 999_999)).andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void guestGetsTableByQrTokenWithHallAndWithoutToken() throws Exception {
        String token = "AbCdEfGhIjKlMnOpQrStUvWxYz012345";
        DiningTable table = tableRepository.save(table(hall1, "1-07", token));

        mvc.perform(get("/api/tables/{qrToken}", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(table.getId()))
                .andExpect(jsonPath("$.number").value("1-07"))
                .andExpect(jsonPath("$.capacity").value(4))
                .andExpect(jsonPath("$.hall.id").value(hall1))
                .andExpect(jsonPath("$.hall.name.kg").value("1-кабат"))
                .andExpect(jsonPath("$.hall.name.ru").value("1 этаж"))
                .andExpect(jsonPath("$.hall.floor").value(1))
                .andExpect(jsonPath("$.qrToken").doesNotExist())
                .andExpect(jsonPath("$.active").doesNotExist())
                .andExpect(jsonPath("$.bookable").doesNotExist());
    }

    @Test
    @WithAnonymousUser
    void inactiveTableIsNotOpenedByQr() throws Exception {
        String token = "InactiveTableToken0123456789abcd";
        DiningTable table = table(hall1, "1-08", token);
        table.setActive(false);
        tableRepository.save(table);

        // тот же ответ, что у несуществующего токена: гость не узнает, что стол есть
        mvc.perform(get("/api/tables/{qrToken}", token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"))
                .andExpect(jsonPath("$.detail").value("Стол не найден: проверьте QR-код"));
    }

    @Test
    @WithAnonymousUser
    void unknownQrTokenReturns404ProblemDetail() throws Exception {
        mvc.perform(get("/api/tables/{qrToken}", "no-such-token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"))
                .andExpect(jsonPath("$.title").value("Не найдено"))
                .andExpect(jsonPath("$.instance").value("/api/tables/no-such-token"));
    }

    @Test
    @WithAnonymousUser
    void adminEndpointsWithoutTokenReturn401() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        create(body(hall1, "1-07", 4)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "WAITER")
    void nonAdminCannotChangeTables() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isForbidden());
        create(body(hall1, "1-07", 4)).andExpect(status().isForbidden());
        mvc.perform(delete(URL + "/{id}", 1)).andExpect(status().isForbidden());
    }

    private ResultActions create(String json) throws Exception {
        return mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private Long saveHall(int floor) {
        Hall hall = new Hall();
        hall.setNameKg(floor + "-кабат");
        hall.setNameRu(floor + " этаж");
        hall.setFloor((short) floor);
        return hallRepository.save(hall).getId();
    }

    private static DiningTable table(Long hallId, String number, String token) {
        DiningTable table = new DiningTable();
        table.setHallId(hallId);
        table.setNumber(number);
        table.setCapacity(4);
        table.setQrToken(token);
        return table;
    }

    private static long idOf(String json) {
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private static String body(Long hallId, String number, int capacity) {
        return """
                {"hallId": %d, "number": "%s", "capacity": %d}
                """.formatted(hallId, number, capacity);
    }

    @Test
    void layoutFieldsAndDemoFlagAreSavedAndValidated() throws Exception {
        String created = create("""
                {"hallId": %d, "number": "2-01", "capacity": 4, "seatType": "SOFA_4", "shape": "RECT",
                 "x": 120.5, "y": 300, "rotation": 90, "width": 40, "height": 24, "demo": true}
                """.formatted(hall1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.seatType").value("SOFA_4"))
                .andExpect(jsonPath("$.shape").value("RECT"))
                .andExpect(jsonPath("$.x").value(120.5))
                .andExpect(jsonPath("$.rotation").value(90))
                .andExpect(jsonPath("$.demo").value(true))
                .andReturn().getResponse().getContentAsString();

        // без полей планировки: не размещён на плане, поворот 0, не DEMO
        create(body(hall1, "2-02", 2))
                .andExpect(jsonPath("$.x").value(nullValue()))
                .andExpect(jsonPath("$.rotation").value(0))
                .andExpect(jsonPath("$.demo").value(false));

        mvc.perform(put(URL + "/{id}", idOf(created)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"hallId": %d, "number": "2-01", "capacity": 4, "x": 1001, "rotation": 360, "width": 0}
                        """.formatted(hall1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItems("x", "rotation", "width")));
        create("""
                {"hallId": %d, "number": "2-03", "capacity": 4, "seatType": "BENCH"}
                """.formatted(hall1)).andExpect(status().isBadRequest());
    }
}
