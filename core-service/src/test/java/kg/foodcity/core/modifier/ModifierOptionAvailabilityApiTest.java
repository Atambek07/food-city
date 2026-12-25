package kg.foodcity.core.modifier;

import static kg.foodcity.core.StaffTokens.manager;
import static kg.foodcity.core.StaffTokens.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * API-тест стоп-листа варианта {@code PATCH /api/manage/modifier-options/{id}/availability} (BK-07, дополнение
 * Атамбека к контракту): повар и менеджер своей точки, настоящий PostgreSQL. Пример: в каше KESE закончилась
 * пшённая крупа — повар ставит вариант «Пшённая» на стоп, гость видит его с available=false.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ModifierOptionAvailabilityApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    DishRepository dishRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    ModifierGroupRepository groupRepository;

    @Autowired
    ModifierOptionRepository optionRepository;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    AppUserRepository userRepository;

    Long kese;
    Long tezTez;
    Long millet;

    @BeforeEach
    void setUp() {
        cleanUp();
        // сотрудники других тестов ссылаются на точки — убираем их, чтобы пересоздать точки
        userRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue("kese");
        tezTez = saveVenue("tez-tez");
        millet = saveOption(saveGroup(saveDish(kese, "Каша")), "Пшённая", "20");
        saveOption(saveGroup(saveDish(tezTez, "Пицца")), "Острый соус", "40");
    }

    // БД общая для всех тестов: группы и варианты уходят вместе с блюдами (ON DELETE CASCADE)
    @AfterEach
    void cleanUp() {
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    /** Повар своей точки ставит вариант на стоп → меню (уже в кэше) сразу отдаёт его с available=false. */
    @Test
    void cookOfOwnVenuePutsOptionOnStopAndMenuShowsItRightAway() throws Exception {
        String option = "$.categories[0].dishes[0].modifierGroups[0].options[0]";
        // меню попадает в кэш с доступным вариантом
        mvc.perform(get("/api/venues/kese/menu")).andExpect(jsonPath(option + ".available").value(true));

        patchAvailability(millet, staff("COOK", kese), "{\"available\": false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(millet))
                .andExpect(jsonPath("$.available").value(false))
                // остальные поля не тронуты
                .andExpect(jsonPath("$.name.ru").value("Пшённая"))
                .andExpect(jsonPath("$.priceDelta").value("20.00"));

        mvc.perform(get("/api/venues/kese/menu"))
                .andExpect(jsonPath(option + ".id").value(millet))
                .andExpect(jsonPath(option + ".available").value(false));

        // менеджер той же точки возвращает вариант
        patchAvailability(millet, manager(kese), "{\"available\": true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
        assertThat(optionRepository.findById(millet).orElseThrow().isAvailable()).isTrue();
    }

    /** Повар чужой точки → 403 (решение Атамбека: свой повар 200, чужой 403, официант 403); без токена → 401. */
    @Test
    void foreignCookOtherRolesAndAnonymousCannotChangeAvailability() throws Exception {
        patchAvailability(millet, staff("COOK", tezTez), "{\"available\": false}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("/problems/forbidden"));
        patchAvailability(millet, manager(tezTez), "{\"available\": false}").andExpect(status().isForbidden());
        patchAvailability(millet, staff("WAITER", kese), "{\"available\": false}").andExpect(status().isForbidden());
        patchAvailability(millet, staff("CASHIER", kese), "{\"available\": false}").andExpect(status().isForbidden());
        patchAvailability(millet, null, "{\"available\": false}").andExpect(status().isUnauthorized());

        assertThat(optionRepository.findById(millet).orElseThrow().isAvailable()).isTrue();
    }

    /** Остальные пути вариантов — по-прежнему только менеджер: повару PUT и DELETE → 403. */
    @Test
    void cookStillCannotEditOrDeleteOptions() throws Exception {
        mvc.perform(put("/api/manage/modifier-options/{id}", millet).with(staff("COOK", kese))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"groupId\": 1, \"name\": {\"kg\": \"x\", \"ru\": \"x\"}, \"priceDelta\": 0}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/manage/modifier-options/{id}", millet).with(staff("COOK", kese)))
                .andExpect(status().isForbidden());
        assertThat(optionRepository.findById(millet)).isPresent();
    }

    @Test
    void missingOptionIs404AndBadBodyIs400() throws Exception {
        patchAvailability(999_999L, staff("COOK", kese), "{\"available\": false}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"));
        patchAvailability(millet, staff("COOK", kese), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("available"))
                .andExpect(jsonPath("$.errors[0].message").value("Укажите available: true или false"));
        assertThat(optionRepository.findById(millet).orElseThrow().isAvailable()).isTrue();
    }

    /** Имя операции — как в дополнении Атамбека к контракту. */
    @Test
    void operationIdMatchesContract() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/manage/modifier-options/{id}/availability'].patch.operationId")
                        .value("setModifierOptionAvailability"));
    }

    private ResultActions patchAvailability(Long optionId, RequestPostProcessor auth, String json) throws Exception {
        var request = patch("/api/manage/modifier-options/{id}/availability", optionId)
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
        category.setNameKg(name);
        category.setNameRu(name);
        Long categoryId = categoryRepository.save(category).getId();

        Dish dish = new Dish();
        dish.setVenueId(venueId);
        dish.setCategoryId(categoryId);
        dish.setNameKg(name);
        dish.setNameRu(name);
        dish.setPrice(new BigDecimal("150.00"));
        dish.setPrepMinutes(10);
        return dishRepository.save(dish).getId();
    }

    private Long saveGroup(Long dishId) {
        ModifierGroup group = new ModifierGroup();
        group.setDishId(dishId);
        group.setNameKg("Тандоо");
        group.setNameRu("Выбор");
        group.setType(ModifierType.SINGLE);
        group.setMinSelect(1);
        group.setMaxSelect(1);
        group.setRequired(true);
        return groupRepository.save(group).getId();
    }

    private Long saveOption(Long groupId, String name, String priceDelta) {
        ModifierOption option = new ModifierOption();
        option.setGroupId(groupId);
        option.setNameKg(name);
        option.setNameRu(name);
        option.setPriceDelta(new BigDecimal(priceDelta).setScale(2));
        return optionRepository.save(option).getId();
    }
}
