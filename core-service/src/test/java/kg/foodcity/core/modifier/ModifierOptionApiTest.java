package kg.foodcity.core.modifier;

import static kg.foodcity.core.StaffTokens.manager;
import static kg.foodcity.core.StaffTokens.staff;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * API-тест вариантов модификаторов. У KESE — «Добавки к чаю» (MULTI) и «Объём» (SINGLE),
 * у Tez Tez — «Соус к пицце». Группы кладём прямо в репозиторий: их API проверяет {@link ModifierGroupApiTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ModifierOptionApiTest {

    private static final String URL = "/api/manage/modifier-options";

    @Autowired
    MockMvc mvc;

    @Autowired
    ModifierGroupRepository groupRepository;

    @Autowired
    ModifierOptionRepository optionRepository;

    @Autowired
    DishRepository dishRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    AppUserRepository userRepository;

    @Autowired
    JdbcTemplate jdbc;

    Long kese;
    Long tezTez;
    Long tea;
    Long teaExtras;
    Long teaVolume;
    Long pizzaSauce;

    @BeforeEach
    void setUp() {
        cleanUp();
        // сотрудники других тестов ссылаются на точки — убираем их, чтобы пересоздать точки
        userRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue("kese", "KESE Чайкана");
        tezTez = saveVenue("tez-tez", "Tez Tez Pizza");
        tea = saveDish(kese, "Чай");
        teaExtras = saveGroup(tea, ModifierType.MULTI, 0, 6, false);
        teaVolume = saveGroup(tea, ModifierType.SINGLE, 1, 1, true);
        pizzaSauce = saveGroup(saveDish(tezTez, "Пицца"), ModifierType.MULTI, 0, 3, false);
    }

    // БД общая для всех тестов: группы и варианты уходят вместе с блюдами (ON DELETE CASCADE)
    @AfterEach
    void cleanUp() {
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    @Test
    void createReturnsMoneyAsStringAndDefaults() throws Exception {
        long id = createdId(send(post(URL), manager(kese), """
                {"groupId": %d, "name": {"kg": "Жалбыз", "ru": "Мята"}, "priceDelta": 30}
                """.formatted(teaExtras))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.groupId").value(teaExtras))
                .andExpect(jsonPath("$.name.kg").value("Жалбыз"))
                .andExpect(jsonPath("$.priceDelta").value("30.00"))
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.sortOrder").value(0)));

        // в БД — numeric(10,2), без потери копеек
        assertThat(jdbc.queryForObject("SELECT price_delta FROM modifier_option WHERE id = ?", BigDecimal.class, id))
                .isEqualByComparingTo("30.00");
        mvc.perform(get(URL + "/{id}", id).with(manager(kese)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name.ru").value("Мята"));
    }

    @Test
    void volumeWithSurchargeAndZeroPriceOption() throws Exception {
        // «Боорсоки: 200 г / 1 кг» (110/450 сом): базовый объём без доплаты, большой — +340
        create(teaVolume, "200 г", "0", 0).andExpect(jsonPath("$.priceDelta").value("0.00"));
        create(teaVolume, "1 кг", "340", 1).andExpect(jsonPath("$.priceDelta").value("340.00"));

        mvc.perform(get(URL).param("groupId", teaVolume.toString()).with(manager(kese)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name.ru").value(contains("200 г", "1 кг")));
    }

    @Test
    void stopListOfOptionViaPutIsVisibleInDish() throws Exception {
        long mint = createdId(create(teaExtras, "Мята", "30", 0));

        send(put(URL + "/{id}", mint), manager(kese), """
                {"groupId": %d, "name": {"kg": "Жалбыз", "ru": "Мята"}, "priceDelta": "35.50", "available": false}
                """.formatted(teaExtras))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.priceDelta").value("35.50"));

        // в админке вариант в стоп-листе виден (его можно вернуть), просто с available = false
        mvc.perform(get("/api/manage/dishes/{id}", tea).with(manager(kese)))
                .andExpect(jsonPath("$.modifierGroups[0].options[0].available").value(false));
    }

    @Test
    void wrongFieldsAre400() throws Exception {
        send(post(URL), manager(kese), """
                {"groupId": %d, "name": {"kg": "Жалбыз"}, "priceDelta": "-1"}
                """.formatted(teaExtras))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder("name.ru", "priceDelta")));
        send(post(URL), manager(kese), """
                {"groupId": %d, "name": {"kg": "Жалбыз", "ru": "Мята"}, "priceDelta": "30.005"}
                """.formatted(teaExtras))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("priceDelta"));
        send(post(URL), manager(kese), """
                {"name": {"kg": "Жалбыз", "ru": "Мята"}}
                """)
                .andExpect(status().isBadRequest());
        mvc.perform(get(URL).with(manager(kese))).andExpect(status().isBadRequest());

        assertThat(optionRepository.count()).isZero();
    }

    @Test
    void foreignVenueIs403() throws Exception {
        long mint = createdId(create(teaExtras, "Мята", "30", 0));

        mvc.perform(get(URL + "/{id}", mint).with(manager(tezTez))).andExpect(status().isForbidden());
        send(put(URL + "/{id}", mint), manager(tezTez), option(pizzaSauce, "Мята", "30"))
                .andExpect(status().isForbidden());
        mvc.perform(delete(URL + "/{id}", mint).with(manager(tezTez))).andExpect(status().isForbidden());
        mvc.perform(get(URL).param("groupId", teaExtras.toString()).with(manager(tezTez)))
                .andExpect(status().isForbidden());
        // в группу KESE менеджер Tez Tez вариант не добавит, и свой вариант в чужую группу не перенесёт
        send(post(URL), manager(tezTez), option(teaExtras, "Соус", "50")).andExpect(status().isForbidden());
        send(put(URL + "/{id}", mint), manager(kese), option(pizzaSauce, "Мята", "30"))
                .andExpect(status().isForbidden());

        assertThat(optionRepository.findById(mint).orElseThrow().getGroupId()).isEqualTo(teaExtras);
    }

    @Test
    void missingGroupInBodyIs400InListIsEmptyAndMissingOptionIs404() throws Exception {
        send(post(URL), manager(kese), option(999_999L, "Мята", "30"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Группа модификаторов с id 999999 не найдена"));
        mvc.perform(get(URL).param("groupId", "999999").with(manager(kese)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get(URL + "/{id}", 999_999).with(manager(kese)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Вариант модификатора с id 999999 не найден"));
        send(put(URL + "/{id}", 999_999), manager(kese), option(teaExtras, "Мята", "30"))
                .andExpect(status().isNotFound());
        mvc.perform(delete(URL + "/{id}", 999_999).with(manager(kese))).andExpect(status().isNotFound());
    }

    @Test
    void optionCanMoveToAnotherOwnGroupAndBeDeleted() throws Exception {
        long id = createdId(create(teaExtras, "1 л", "160", 0));

        send(put(URL + "/{id}", id), manager(kese), option(teaVolume, "1 л", "160"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groupId").value(teaVolume));

        mvc.perform(delete(URL + "/{id}", id).with(manager(kese))).andExpect(status().isNoContent());
        assertThat(optionRepository.existsById(id)).isFalse();
    }

    @Test
    void withoutTokenIs401AndOtherRolesAre403() throws Exception {
        mvc.perform(get(URL).param("groupId", teaExtras.toString())).andExpect(status().isUnauthorized());
        mvc.perform(get(URL).param("groupId", teaExtras.toString()).with(staff("WAITER", null)))
                .andExpect(status().isForbidden());
        send(post(URL), staff("ADMIN", null), option(teaExtras, "Мята", "30")).andExpect(status().isForbidden());
    }

    /** Имена операций — как в контракте фронта (frontend/src/api/core.d.ts): по ним фронт зовёт API. */
    @Test
    void operationIdsMatchFrontendContract() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/manage/modifier-options'].get.operationId")
                        .value("listModifierOptions"))
                .andExpect(jsonPath("$.paths['/api/manage/modifier-options'].post.operationId")
                        .value("createModifierOption"))
                .andExpect(jsonPath("$.paths['/api/manage/modifier-options/{id}'].get.operationId")
                        .value("getModifierOption"))
                .andExpect(jsonPath("$.paths['/api/manage/modifier-options/{id}'].put.operationId")
                        .value("updateModifierOption"))
                .andExpect(jsonPath("$.paths['/api/manage/modifier-options/{id}'].delete.operationId")
                        .value("deleteModifierOption"));
    }

    private ResultActions create(Long groupId, String nameRu, String priceDelta, int sortOrder) throws Exception {
        return send(post(URL), manager(kese), """
                {"groupId": %d, "name": {"kg": "%s", "ru": "%s"}, "priceDelta": "%s", "sortOrder": %d}
                """.formatted(groupId, nameRu, nameRu, priceDelta, sortOrder))
                .andExpect(status().isCreated());
    }

    private static String option(Long groupId, String nameRu, String priceDelta) {
        return """
                {"groupId": %d, "name": {"kg": "%s", "ru": "%s"}, "priceDelta": "%s"}
                """.formatted(groupId, nameRu, nameRu, priceDelta);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, RequestPostProcessor auth, String json)
            throws Exception {
        request.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(auth == null ? request : request.with(auth));
    }

    private static long createdId(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    private Long saveVenue(String slug, String name) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(name);
        venue.setNameRu(name);
        return venueRepository.save(venue).getId();
    }

    private Long saveDish(Long venueId, String name) {
        Category category = new Category();
        category.setVenueId(venueId);
        category.setNameKg("Меню");
        category.setNameRu("Меню");
        Dish dish = new Dish();
        dish.setVenueId(venueId);
        dish.setCategoryId(categoryRepository.save(category).getId());
        dish.setNameKg(name);
        dish.setNameRu(name);
        dish.setPrice(new BigDecimal("150.00"));
        dish.setPrepMinutes(5);
        return dishRepository.save(dish).getId();
    }

    private Long saveGroup(Long dishId, ModifierType type, int min, int max, boolean required) {
        ModifierGroup group = new ModifierGroup();
        group.setDishId(dishId);
        group.setNameKg("Группа");
        group.setNameRu("Группа");
        group.setType(type);
        group.setMinSelect(min);
        group.setMaxSelect(max);
        group.setRequired(required);
        return groupRepository.save(group).getId();
    }
}
