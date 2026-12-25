package kg.foodcity.core.dish;

import static kg.foodcity.core.StaffTokens.manager;
import static kg.foodcity.core.StaffTokens.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * API-тест стоп-листа блюда {@code PATCH /api/manage/dishes/{id}/availability} (BK-07): повар и менеджер своей
 * точки, настоящий PostgreSQL. Критерий карточки: повар KESE ставит плов на стоп → в меню плов с available=false;
 * повар Tez Tez пробует то же → 403.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DishAvailabilityApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    DishRepository dishRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    AppUserRepository userRepository;

    Long kese;
    Long tezTez;
    Long plov;

    @BeforeEach
    void setUp() {
        cleanUp();
        // сотрудники других тестов ссылаются на точки — убираем их, чтобы пересоздать точки
        userRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue("kese");
        tezTez = saveVenue("tez-tez");
        plov = saveDish(kese, "Плов");
        saveDish(tezTez, "Пепперони");
    }

    @AfterEach
    void cleanUp() {
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    /** Критерий карточки: повар KESE ставит плов на стоп → меню (уже лежащее в кэше) сразу отдаёт available=false. */
    @Test
    void cookOfOwnVenuePutsDishOnStopAndMenuShowsItRightAway() throws Exception {
        // меню попадает в кэш с доступным пловом
        mvc.perform(get("/api/venues/kese/menu"))
                .andExpect(jsonPath("$.categories[0].dishes[0].available").value(true));

        patchAvailability(plov, staff("COOK", kese), "{\"available\": false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(plov))
                .andExpect(jsonPath("$.available").value(false))
                // version выросла — старая форма менеджера получит 409
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.modifierGroups").isArray());

        // в меню плов остаётся, но на стопе
        mvc.perform(get("/api/venues/kese/menu"))
                .andExpect(jsonPath("$.categories[0].dishes[0].id").value(plov))
                .andExpect(jsonPath("$.categories[0].dishes[0].available").value(false));

        // менеджер той же точки возвращает блюдо
        patchAvailability(plov, manager(kese), "{\"available\": true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.version").value(2));
        assertThat(dishRepository.findById(plov).orElseThrow().isAvailable()).isTrue();
    }

    /** Критерий карточки: повар Tez Tez → 403; роли без стоп-листа → 403; без токена → 401. Блюдо не меняется. */
    @Test
    void foreignCookOtherRolesAndAnonymousCannotChangeAvailability() throws Exception {
        patchAvailability(plov, staff("COOK", tezTez), "{\"available\": false}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("/problems/forbidden"));
        patchAvailability(plov, manager(tezTez), "{\"available\": false}").andExpect(status().isForbidden());
        patchAvailability(plov, staff("WAITER", kese), "{\"available\": false}").andExpect(status().isForbidden());
        patchAvailability(plov, staff("CASHIER", kese), "{\"available\": false}").andExpect(status().isForbidden());
        patchAvailability(plov, staff("ADMIN", null), "{\"available\": false}").andExpect(status().isForbidden());
        patchAvailability(plov, null, "{\"available\": false}").andExpect(status().isUnauthorized());

        Dish unchanged = dishRepository.findById(plov).orElseThrow();
        assertThat(unchanged.isAvailable()).isTrue();
        assertThat(unchanged.getVersion()).isZero();
    }

    @Test
    void missingDishIs404AndBadBodyIs400() throws Exception {
        patchAvailability(999_999L, staff("COOK", kese), "{\"available\": false}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"));
        patchAvailability(plov, staff("COOK", kese), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("available"))
                .andExpect(jsonPath("$.errors[0].message").value("Укажите available: true или false"));
        patchAvailability(plov, staff("COOK", kese), "{\"available\": \"может быть\"}")
                .andExpect(status().isBadRequest());
        assertThat(dishRepository.findById(plov).orElseThrow().isAvailable()).isTrue();
    }

    /** Имя операции — как в контракте фронта (frontend/src/api/core.d.ts). */
    @Test
    void operationIdMatchesFrontendContract() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/manage/dishes/{id}/availability'].patch.operationId")
                        .value("setDishAvailability"));
    }

    private ResultActions patchAvailability(Long dishId, RequestPostProcessor auth, String json) throws Exception {
        var request = patch("/api/manage/dishes/{id}/availability", dishId)
                .contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(auth == null ? request : request.with(auth));
    }

    private Long saveVenue(String slug) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(slug);
        venue.setNameRu(slug);
        return venueRepository.save(venue).getId();
    }

    private Long saveDish(Long venueId, String name) {
        Category category = new Category();
        category.setVenueId(venueId);
        category.setNameKg("Горячее");
        category.setNameRu("Горячее");
        Long categoryId = categoryRepository.save(category).getId();

        Dish dish = new Dish();
        dish.setVenueId(venueId);
        dish.setCategoryId(categoryId);
        dish.setNameKg(name);
        dish.setNameRu(name);
        dish.setPrice(new BigDecimal("350.00"));
        dish.setPrepMinutes(20);
        return dishRepository.save(dish).getId();
    }
}
