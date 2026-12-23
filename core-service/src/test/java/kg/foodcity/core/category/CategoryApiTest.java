package kg.foodcity.core.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static kg.foodcity.core.StaffTokens.manager;
import static kg.foodcity.core.StaffTokens.staff;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * API-тест категорий: HTTP → контроллер → сервис → настоящий PostgreSQL → JSON.
 * Две точки — KESE и Tez Tez — и менеджер каждой с токеном, где {@code venueId} своей точки.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CategoryApiTest {

    private static final String URL = "/api/manage/categories";

    @Autowired
    MockMvc mvc;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    DishRepository dishRepository;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    AppUserRepository userRepository;

    @Autowired
    DataSource dataSource;

    Long kese;
    Long tezTez;

    @BeforeEach
    void setUp() {
        cleanUp();
        // сотрудники других тестов ссылаются на точки — убираем их, чтобы пересоздать точки
        userRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue("kese", "KESE Чайкана");
        tezTez = saveVenue("tez-tez", "Tez Tez Pizza");
    }

    // БД общая для всех тестов: категории и блюда не оставляем, иначе чужие тесты не смогут удалить точки
    @AfterEach
    void cleanUp() {
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    @Test
    void managerCrudOwnCategory() throws Exception {
        String created = send(post(URL), manager(kese), """
                {"name": {"kg": "Ысык тамактар", "ru": "Горячее"}, "station": "HOT", "sortOrder": 2}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.venueId").value(kese))
                .andExpect(jsonPath("$.name.kg").value("Ысык тамактар"))
                .andExpect(jsonPath("$.name.ru").value("Горячее"))
                .andExpect(jsonPath("$.station").value("HOT"))
                .andExpect(jsonPath("$.sortOrder").value(2))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();

        mvc.perform(get(URL + "/" + id).with(manager(kese)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name.ru").value("Горячее"));

        send(put(URL + "/" + id), manager(kese), """
                {"name": {"kg": "Суусундуктар", "ru": "Напитки"}, "station": null}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name.ru").value("Напитки"))
                .andExpect(jsonPath("$.station").value(nullValue()))
                .andExpect(jsonPath("$.sortOrder").value(0));

        mvc.perform(delete(URL + "/" + id).with(manager(kese)))
                .andExpect(status().isNoContent());
        assertThat(categoryRepository.existsById(id)).isFalse();
    }

    @Test
    void listShowsOnlyOwnVenueInMenuOrder() throws Exception {
        saveCategory(kese, "Второе", 2);
        saveCategory(kese, "Первое", 1);
        saveCategory(tezTez, "Пицца", 0);

        mvc.perform(get(URL).with(manager(kese)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].name.ru").value("Первое"))
                .andExpect(jsonPath("$[1].name.ru").value("Второе"));
    }

    @Test
    void venueIdInBodyIsIgnoredVenueComesFromToken() throws Exception {
        send(post(URL), manager(kese), """
                {"venueId": %d, "name": {"kg": "Пицца", "ru": "Пицца"}}
                """.formatted(tezTez))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.venueId").value(kese));
    }

    @Test
    void foreignCategoryIs403() throws Exception {
        long foreign = saveCategory(tezTez, "Пицца", 0);

        mvc.perform(get(URL + "/" + foreign).with(manager(kese)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("/problems/forbidden"));
        send(put(URL + "/" + foreign), manager(kese), """
                {"name": {"kg": "Взлом", "ru": "Взлом"}}
                """)
                .andExpect(status().isForbidden());
        mvc.perform(delete(URL + "/" + foreign).with(manager(kese)))
                .andExpect(status().isForbidden());

        assertThat(categoryRepository.findById(foreign)).get()
                .extracting(Category::getNameRu).isEqualTo("Пицца");
    }

    @Test
    void namesOnBothLanguagesAreRequired() throws Exception {
        send(post(URL), manager(kese), """
                {"name": {"kg": "", "ru": "Горячее"}}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name.kg"));
        send(post(URL), manager(kese), """
                {"name": {"kg": "Ысык"}}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name.ru"));
        send(post(URL), manager(kese), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        assertThat(categoryRepository.count()).isZero();
    }

    @Test
    void barOrUnknownStationIs400() throws Exception {
        send(post(URL), manager(kese), """
                {"name": {"kg": "Бар", "ru": "Бар"}, "station": "BAR_1"}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"));
        assertThat(categoryRepository.count()).isZero();
    }

    @Test
    void categoryWithDishesIs409() throws Exception {
        long id = saveCategory(kese, "Горячее", 0);
        saveDish(kese, id);

        mvc.perform(delete(URL + "/" + id).with(manager(kese)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail")
                        .value("В категории есть блюда, сначала удалите их или перенесите в другую категорию"));
        assertThat(categoryRepository.existsById(id)).isTrue();
    }

    @Test
    void unknownIdIs404() throws Exception {
        mvc.perform(get(URL + "/999999").with(manager(kese)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"));
        send(put(URL + "/999999"), manager(kese), """
                {"name": {"kg": "x", "ru": "x"}}
                """)
                .andExpect(status().isNotFound());
        mvc.perform(delete(URL + "/999999").with(manager(kese)))
                .andExpect(status().isNotFound());
    }

    @Test
    void withoutTokenIs401() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        send(post(URL), null, """
                {"name": {"kg": "x", "ru": "x"}}
                """)
                .andExpect(status().isUnauthorized());
    }

    @Test
    void otherRolesAre403() throws Exception {
        mvc.perform(get(URL).with(staff("COOK", kese))).andExpect(status().isForbidden());
        mvc.perform(get(URL).with(staff("ADMIN", null))).andExpect(status().isForbidden());
        mvc.perform(get(URL).with(staff("CUSTOMER", null))).andExpect(status().isForbidden());
    }

    /**
     * Настоящая гонка в PostgreSQL. Второе соединение добавляет блюдо в категорию и пока не коммитит: наша проверка
     * «блюд нет» его не видит, а DELETE категории ждёт его блокировку. После коммита база отклоняет удаление
     * внешним ключом — клиент должен получить 409, а не 500.
     */
    @Test
    void dishAddedWhileCategoryIsBeingDeletedGives409Not500() throws Exception {
        long category = saveCategory(kese, "Горячее", 0);
        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            try (PreparedStatement insert = other.prepareStatement("""
                    INSERT INTO dish (venue_id, category_id, name_kg, name_ru, price, prep_minutes)
                    VALUES (?, ?, 'Лагман', 'Лагман', 350, 20)""")) {
                insert.setLong(1, kese);
                insert.setLong(2, category);
                insert.executeUpdate();
            }

            CompletableFuture<Integer> deletion = CompletableFuture.supplyAsync(() -> {
                try {
                    return mvc.perform(delete(URL + "/{id}", category).with(manager(kese)))
                            .andReturn().getResponse().getStatus();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            waitUntilSomeoneWaitsForLock(deletion);
            other.commit();

            assertThat(deletion.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(categoryRepository.existsById(category)).isTrue();
    }

    /** Ждём, пока DELETE встанет в очередь за блокировкой (pg_locks), — иначе гонка не воспроизведена. */
    private void waitUntilSomeoneWaitsForLock(CompletableFuture<?> deletion) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000;
        try (Connection watcher = dataSource.getConnection();
                PreparedStatement waiting = watcher.prepareStatement("SELECT count(*) FROM pg_locks WHERE NOT granted")) {
            while (System.currentTimeMillis() < deadline) {
                try (ResultSet rs = waiting.executeQuery()) {
                    rs.next();
                    if (rs.getLong(1) > 0) {
                        return;
                    }
                }
                assertThat(deletion).as("DELETE должен ждать блокировку, а не закончиться сразу").isNotDone();
                Thread.sleep(50);
            }
        }
        throw new AssertionError("DELETE категории так и не стал ждать блокировку");
    }

    /** Имена операций — как в контракте фронта (frontend/src/api/core.d.ts): по ним фронт зовёт API. */
    @Test
    void operationIdsMatchFrontendContract() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/manage/categories'].get.operationId").value("listCategories"))
                .andExpect(jsonPath("$.paths['/api/manage/categories'].post.operationId").value("createCategory"))
                .andExpect(jsonPath("$.paths['/api/manage/categories/{id}'].get.operationId").value("getCategory"))
                .andExpect(jsonPath("$.paths['/api/manage/categories/{id}'].put.operationId").value("updateCategory"))
                .andExpect(jsonPath("$.paths['/api/manage/categories/{id}'].delete.operationId").value("deleteCategory"));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, RequestPostProcessor auth, String json)
            throws Exception {
        request.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(auth == null ? request : request.with(auth));
    }

    private Long saveVenue(String slug, String name) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(name);
        venue.setNameRu(name);
        return venueRepository.save(venue).getId();
    }

    private long saveCategory(Long venueId, String nameRu, int sortOrder) {
        Category category = new Category();
        category.setVenueId(venueId);
        category.setNameKg(nameRu);
        category.setNameRu(nameRu);
        category.setSortOrder(sortOrder);
        return categoryRepository.save(category).getId();
    }

    private void saveDish(Long venueId, Long categoryId) {
        Dish dish = new Dish();
        dish.setVenueId(venueId);
        dish.setCategoryId(categoryId);
        dish.setNameKg("Лагман");
        dish.setNameRu("Лагман");
        dish.setPrice(new BigDecimal("350.00"));
        dish.setPrepMinutes(20);
        dishRepository.save(dish);
    }
}
