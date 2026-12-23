package kg.foodcity.core.hall;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.table.DiningTable;
import kg.foodcity.core.table.DiningTableRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * API-тест залов: HTTP → контроллер → сервис → настоящий PostgreSQL (Testcontainers) → JSON.
 * Проверяет контракт BK-03: пути, коды, ProblemDetail, правила удаления и доступ только для ADMIN.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@WithMockUser(roles = "ADMIN")
class HallApiTest {

    private static final String URL = "/api/admin/halls";

    @Autowired
    MockMvc mvc;

    @Autowired
    HallRepository hallRepository;

    @Autowired
    DiningTableRepository tableRepository;

    @Autowired
    AppUserRepository userRepository;

    // Контейнер БД общий для всех тестов: чистим в порядке внешних ключей (официанты и столы ссылаются на зал)
    @BeforeEach
    void cleanTables() {
        userRepository.deleteAll();
        tableRepository.deleteAll();
        hallRepository.deleteAll();
    }

    @Test
    void createGetUpdateListAndDeleteHall() throws Exception {
        create(body(3, false)).andExpect(status().isCreated());
        long id = idOf(create(body(1, true))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.name.kg").value("1-кабат"))
                .andExpect(jsonPath("$.name.ru").value("1 этаж"))
                .andExpect(jsonPath("$.floor").value(1))
                .andExpect(jsonPath("$.bookable").value(true))
                .andReturn().getResponse().getContentAsString());

        mvc.perform(get(URL + "/{id}", id)).andExpect(status().isOk()).andExpect(jsonPath("$.floor").value(1));

        mvc.perform(put(URL + "/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body(2, false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name.ru").value("2 этаж"))
                .andExpect(jsonPath("$.bookable").value(false));

        // список по этажам снизу вверх
        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].floor").value(2))
                .andExpect(jsonPath("$[1].floor").value(3));

        mvc.perform(delete(URL + "/{id}", id)).andExpect(status().isNoContent());
        mvc.perform(get(URL + "/{id}", id)).andExpect(status().isNotFound());
    }

    @Test
    void bookableDefaultsToFalse() throws Exception {
        create("""
                {"name": {"kg": "1-кабат", "ru": "1 этаж"}, "floor": 1}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bookable").value(false));
    }

    @Test
    void invalidBodyReturns400WithFieldErrors() throws Exception {
        create("""
                {"name": {"kg": "", "ru": "1 этаж"}, "floor": 0}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.errors[?(@.field == 'name.kg')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'floor')]").exists());

        create("""
                {"name": {"kg": "1-кабат", "ru": "1 этаж"}}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'floor')]").exists());
    }

    @Test
    void floorOutOfSmallintRangeReturns400() throws Exception {
        create("""
                {"name": {"kg": "1-кабат", "ru": "1 этаж"}, "floor": 40000}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"));
    }

    @Test
    void deleteHallWithTablesReturns409() throws Exception {
        long id = idOf(create(body(1, false)).andReturn().getResponse().getContentAsString());
        DiningTable table = new DiningTable();
        table.setHallId(id);
        table.setNumber("1-01");
        table.setCapacity(4);
        table.setQrToken("AbCdEfGhIjKlMnOpQrStUvWxYz012345");
        tableRepository.save(table);

        mvc.perform(delete(URL + "/{id}", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/conflict"))
                .andExpect(jsonPath("$.detail").value("В зале есть столы, сначала удалите их или перенесите в другой зал"));
        mvc.perform(get(URL + "/{id}", id)).andExpect(status().isOk());
    }

    @Test
    void unknownIdReturns404ProblemDetail() throws Exception {
        mvc.perform(get(URL + "/{id}", 999_999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"))
                .andExpect(jsonPath("$.detail").value("Зал с id 999999 не найден"))
                .andExpect(jsonPath("$.instance").value("/api/admin/halls/999999"));
        mvc.perform(put(URL + "/{id}", 999_999).contentType(MediaType.APPLICATION_JSON).content(body(1, false)))
                .andExpect(status().isNotFound());
        mvc.perform(delete(URL + "/{id}", 999_999)).andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void withoutTokenReturns401() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        create(body(1, false)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "CASHIER")
    void nonAdminReturns403() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isForbidden());
        create(body(1, false)).andExpect(status().isForbidden());
        mvc.perform(delete(URL + "/{id}", 1)).andExpect(status().isForbidden());
    }

    private ResultActions create(String json) throws Exception {
        return mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static long idOf(String json) {
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private static String body(int floor, boolean bookable) {
        return """
                {"name": {"kg": "%d-кабат", "ru": "%d этаж"}, "floor": %d, "bookable": %b}
                """.formatted(floor, floor, floor, bookable);
    }
}
