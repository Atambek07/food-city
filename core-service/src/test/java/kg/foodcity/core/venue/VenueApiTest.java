package kg.foodcity.core.venue;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.sql.SQLException;
import kg.foodcity.core.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * API-тест: весь путь запроса HTTP → контроллер → сервис → настоящий PostgreSQL (Testcontainers) → JSON.
 * Ловит то, чего не видит unit-тест: маппинг JSON, Bean Validation, миграцию, UNIQUE в БД, формат ошибок.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
// Админка точек — только ADMIN; сами границы ролей проверяет SecurityRulesTest
@WithMockUser(roles = "ADMIN")
class VenueApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    VenueRepository venueRepository;

    // Контейнер БД общий для всех тестов, поэтому каждый тест начинает с пустой таблицы
    @BeforeEach
    void cleanTable() {
        venueRepository.deleteAll();
    }

    @Test
    void createdVenueAppearsInPublicListSortedBySortOrder() throws Exception {
        create(body("drinks", 3)).andExpect(status().isCreated());
        create(body("kese", 1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.name.kg").value("Кесе"))
                .andExpect(jsonPath("$.name.ru").value("Кесе Чайкана"))
                .andExpect(jsonPath("$.ratingAvg").value(0))
                .andExpect(jsonPath("$.isPaused").value(false))
                // часов у новой точки ещё нет — она закрыта (BK-08), пока менеджер или админ не задаст часы
                .andExpect(jsonPath("$.isOpenNow").value(false))
                .andExpect(jsonPath("$.hours", hasSize(0)))
                .andExpect(jsonPath("$.paused").doesNotExist());

        mvc.perform(get("/api/venues"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].slug").value("kese"))
                .andExpect(jsonPath("$[1].slug").value("drinks"));
    }

    @Test
    void updateChangesVenue() throws Exception {
        long id = idOf(create(body("kese", 1)).andReturn().getResponse().getContentAsString());

        mvc.perform(put("/api/admin/venues/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("kese-chaikana", 2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("kese-chaikana"))
                .andExpect(jsonPath("$.sortOrder").value(2));
        mvc.perform(get("/api/admin/venues/{id}", id))
                .andExpect(jsonPath("$.slug").value("kese-chaikana"));
        mvc.perform(get("/api/admin/venues")).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void invalidBodyReturns400WithFieldErrors() throws Exception {
        create("""
                {"slug": "Kese Chaikana", "name": {"kg": "", "ru": "Кесе"}}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.instance").value("/api/admin/venues"))
                .andExpect(jsonPath("$.errors[?(@.field == 'slug')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'name.kg')]").exists());
    }

    @Test
    void negativeSortOrderAndLongUrlReturn400() throws Exception {
        String longUrl = "https://x.kg/" + "a".repeat(500);
        create("""
                {"slug": "kese", "name": {"kg": "Кесе", "ru": "Кесе"}, "logoUrl": "%s", "sortOrder": -1}
                """.formatted(longUrl))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'sortOrder')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field == 'logoUrl')]").exists());
    }

    /** Гонка двух запросов мимо проверки сервиса: дубль ловит UNIQUE в БД с SQLState 23505 (→ 409 в обработчике). */
    @Test
    void databaseRejectsDuplicateSlugWithUniqueViolation() {
        venueRepository.saveAndFlush(venue("kese"));

        assertThatThrownBy(() -> venueRepository.saveAndFlush(venue("kese")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .extracting(e -> ((SQLException) ((DataIntegrityViolationException) e).getMostSpecificCause())
                        .getSQLState())
                .isEqualTo("23505");
    }

    @Test
    void duplicateSlugReturns409() throws Exception {
        create(body("kese", 1)).andExpect(status().isCreated());

        create(body("kese", 2))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/conflict"))
                .andExpect(jsonPath("$.detail").value("Точка со slug «kese» уже есть"));
    }

    @Test
    void unknownIdReturns404ProblemDetail() throws Exception {
        mvc.perform(get("/api/admin/venues/{id}", 999_999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"))
                .andExpect(jsonPath("$.title").value("Не найдено"))
                .andExpect(jsonPath("$.instance").value("/api/admin/venues/999999"));
    }

    private ResultActions create(String json) throws Exception {
        return mvc.perform(post("/api/admin/venues").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static long idOf(String json) {
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private static Venue venue(String slug) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg("Кесе");
        venue.setNameRu("Кесе");
        return venue;
    }

    private static String body(String slug, int sortOrder) {
        return """
                {"slug": "%s", "name": {"kg": "Кесе", "ru": "Кесе Чайкана"}, "isPaused": false, "sortOrder": %d}
                """.formatted(slug, sortOrder);
    }
}
