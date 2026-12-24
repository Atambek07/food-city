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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * API-тест групп модификаторов: HTTP → контроллер → сервис → настоящий PostgreSQL → JSON.
 * Точки KESE и Tez Tez; у KESE два блюда (каша, чай), у Tez Tez — пицца.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ModifierGroupApiTest {

    private static final String URL = "/api/manage/modifier-groups";
    private static final String OPTIONS = "/api/manage/modifier-options";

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

    Long kese;
    Long tezTez;
    Long porridge;
    Long tea;
    Long pizza;

    @BeforeEach
    void setUp() {
        cleanUp();
        // сотрудники других тестов ссылаются на точки — убираем их, чтобы пересоздать точки
        userRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue("kese", "KESE Чайкана");
        tezTez = saveVenue("tez-tez", "Tez Tez Pizza");
        Long keseMenu = saveCategory(kese);
        porridge = saveDish(kese, keseMenu, "Каша");
        tea = saveDish(kese, keseMenu, "Чай");
        pizza = saveDish(tezTez, saveCategory(tezTez), "Пицца");
    }

    // БД общая для всех тестов: группы и варианты уходят вместе с блюдами (ON DELETE CASCADE)
    @AfterEach
    void cleanUp() {
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    /** Критерий карточки: в API собираются «Каша» (SINGLE, 3 варианта, доплата 0) и «Добавки к чаю» (MULTI). */
    @Test
    void porridgeAndTeaExtrasFromRealMenuCanBeBuilt() throws Exception {
        long choice = createdId(send(post(URL), manager(kese), group(porridge, "SINGLE", 1, 1, true))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.dishId").value(porridge))
                .andExpect(jsonPath("$.name.ru").value("Выбор"))
                .andExpect(jsonPath("$.type").value("SINGLE"))
                .andExpect(jsonPath("$.minSelect").value(1))
                .andExpect(jsonPath("$.maxSelect").value(1))
                .andExpect(jsonPath("$.required").value(true))
                .andExpect(jsonPath("$.sortOrder").value(0))
                .andExpect(jsonPath("$.options", hasSize(0))));
        addOption(choice, "Рисовая", "0", 0);
        addOption(choice, "Пшённая", "0", 1);
        addOption(choice, "Овсяная", "0", 2);

        long extras = createdId(send(post(URL), manager(kese), group(tea, "MULTI", 0, 6, false))
                .andExpect(status().isCreated()));
        addOption(extras, "Мята", "30", 0);
        addOption(extras, "Мёд", "70", 1);
        addOption(extras, "Лимон", "80", 2);

        // группа отдаётся сразу с вариантами — в порядке меню, деньги строкой
        mvc.perform(get(URL + "/{id}", choice).with(manager(kese)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.options[*].name.ru").value(contains(
                        "Рисовая", "Пшённая", "Овсяная")))
                .andExpect(jsonPath("$.options[0].priceDelta").value("0.00"));
        mvc.perform(get(URL).param("dishId", tea.toString()).with(manager(kese)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].type").value("MULTI"))
                .andExpect(jsonPath("$[0].options[*].priceDelta").value(contains(
                        "30.00", "70.00", "80.00")));

        // группы видны и в самом блюде: Dish.modifierGroups — в одном блюде и в списке блюд
        mvc.perform(get("/api/manage/dishes/{id}", porridge).with(manager(kese)))
                .andExpect(jsonPath("$.modifierGroups", hasSize(1)))
                .andExpect(jsonPath("$.modifierGroups[0].options", hasSize(3)));
        mvc.perform(get("/api/manage/dishes").with(manager(kese)))
                .andExpect(jsonPath("$[?(@.id == %d)].modifierGroups[0].type", porridge).value("SINGLE"))
                .andExpect(jsonPath("$[?(@.id == %d)].modifierGroups[0].options[2].name.ru", tea).value("Лимон"));
    }

    @Test
    void twoGroupsOnOneDishComeInSortOrder() throws Exception {
        // «Лимонад»: «Объём 400 мл / 1 л» показываем после «Вкуса», хотя создали первым
        send(post(URL), manager(kese), group(tea, "SINGLE", 1, 1, true, "Объём", 2)).andExpect(status().isCreated());
        send(post(URL), manager(kese), group(tea, "SINGLE", 1, 1, true, "Вкус", 1)).andExpect(status().isCreated());

        mvc.perform(get(URL).param("dishId", tea.toString()).with(manager(kese)))
                .andExpect(jsonPath("$[*].name.ru").value(contains("Вкус", "Объём")));
    }

    /** Критерий карточки: неверная структура → 400 с понятным текстом, в БД ничего не попадает. */
    @Test
    void wrongStructureIs400WithClearText() throws Exception {
        send(post(URL), manager(kese), group(porridge, "SINGLE", 0, 2, false))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "В группе SINGLE гость выбирает один вариант: maxSelect должен быть 1"));
        send(post(URL), manager(kese), group(porridge, "MULTI", 3, 2, false))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("minSelect не может быть больше maxSelect"));
        send(post(URL), manager(kese), group(porridge, "MULTI", 0, 3, true))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Обязательная группа: minSelect должен быть не меньше 1"));

        assertThat(groupRepository.count()).isZero();
    }

    @Test
    void wrongFieldsAre400WithFieldNames() throws Exception {
        send(post(URL), manager(kese), """
                {"dishId": %d, "name": {"kg": "Тандоо"}, "minSelect": -1, "maxSelect": 0}
                """.formatted(porridge))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder(
                        "name.ru", "type", "minSelect", "maxSelect", "required")));
        // неизвестный тип Jackson не прочитает
        send(post(URL), manager(kese), group(porridge, "ONE", 1, 1, true)).andExpect(status().isBadRequest());
        // dishId в списке обязателен
        mvc.perform(get(URL).with(manager(kese))).andExpect(status().isBadRequest());
    }

    /** Критерий карточки: чужая точка → 403 (правила Атамбека для тела запроса и для списка). */
    @Test
    void foreignVenueIs403() throws Exception {
        long id = createdId(send(post(URL), manager(kese), group(porridge, "SINGLE", 1, 1, true)));

        mvc.perform(get(URL + "/{id}", id).with(manager(tezTez))).andExpect(status().isForbidden());
        send(put(URL + "/{id}", id), manager(tezTez), group(pizza, "SINGLE", 1, 1, true))
                .andExpect(status().isForbidden());
        mvc.perform(delete(URL + "/{id}", id).with(manager(tezTez))).andExpect(status().isForbidden());
        mvc.perform(get(URL).param("dishId", porridge.toString()).with(manager(tezTez)))
                .andExpect(status().isForbidden());
        // группу к блюду KESE менеджер Tez Tez не создаст
        send(post(URL), manager(tezTez), group(porridge, "SINGLE", 1, 1, true)).andExpect(status().isForbidden());

        assertThat(groupRepository.count()).isEqualTo(1);
    }

    @Test
    void missingDishInBodyIs400AndInListIsEmpty() throws Exception {
        send(post(URL), manager(kese), group(999_999L, "SINGLE", 1, 1, true))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Блюдо с id 999999 не найдено"));
        mvc.perform(get(URL).param("dishId", "999999").with(manager(kese)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void missingGroupIs404() throws Exception {
        mvc.perform(get(URL + "/{id}", 999_999).with(manager(kese)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Группа модификаторов с id 999999 не найдена"));
        send(put(URL + "/{id}", 999_999), manager(kese), group(porridge, "SINGLE", 1, 1, true))
                .andExpect(status().isNotFound());
        mvc.perform(delete(URL + "/{id}", 999_999).with(manager(kese))).andExpect(status().isNotFound());
    }

    @Test
    void updateChangesGroupAndCanMoveItToAnotherOwnDish() throws Exception {
        long id = createdId(send(post(URL), manager(kese), group(porridge, "SINGLE", 1, 1, true)));

        send(put(URL + "/{id}", id), manager(kese), group(tea, "MULTI", 0, 3, false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dishId").value(tea))
                .andExpect(jsonPath("$.type").value("MULTI"))
                .andExpect(jsonPath("$.maxSelect").value(3))
                .andExpect(jsonPath("$.required").value(false));
        // на блюдо чужой точки — нельзя, и структура при PUT проверяется так же
        send(put(URL + "/{id}", id), manager(kese), group(pizza, "MULTI", 0, 3, false))
                .andExpect(status().isForbidden());
        send(put(URL + "/{id}", id), manager(kese), group(tea, "SINGLE", 0, 3, false))
                .andExpect(status().isBadRequest());

        assertThat(groupRepository.findById(id).orElseThrow().getDishId()).isEqualTo(tea);
    }

    @Test
    void deletingGroupDeletesItsOptionsAndDeletingDishDeletesItsGroups() throws Exception {
        long first = createdId(send(post(URL), manager(kese), group(porridge, "SINGLE", 1, 1, true)));
        long option = addOption(first, "Рисовая", "0", 0);
        long second = createdId(send(post(URL), manager(kese), group(tea, "MULTI", 0, 2, false)));
        long teaOption = addOption(second, "Мята", "30", 0);

        mvc.perform(delete(URL + "/{id}", first).with(manager(kese))).andExpect(status().isNoContent());
        mvc.perform(get(URL + "/{id}", first).with(manager(kese))).andExpect(status().isNotFound());
        mvc.perform(get(OPTIONS + "/{id}", option).with(manager(kese))).andExpect(status().isNotFound());

        // решение Атамбека: удалили блюдо — его группы и варианты удалились вместе с ним
        mvc.perform(delete("/api/manage/dishes/{id}", tea).with(manager(kese))).andExpect(status().isNoContent());
        assertThat(groupRepository.existsById(second)).isFalse();
        assertThat(optionRepository.existsById(teaOption)).isFalse();
    }

    @Test
    void withoutTokenIs401AndOtherRolesAre403() throws Exception {
        mvc.perform(get(URL).param("dishId", porridge.toString())).andExpect(status().isUnauthorized());
        mvc.perform(get(URL).param("dishId", porridge.toString()).with(staff("COOK", kese)))
                .andExpect(status().isForbidden());
        send(post(URL), staff("ADMIN", null), group(porridge, "SINGLE", 1, 1, true))
                .andExpect(status().isForbidden());
    }

    /** Имена операций — как в контракте фронта (frontend/src/api/core.d.ts): по ним фронт зовёт API. */
    @Test
    void operationIdsMatchFrontendContract() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/manage/modifier-groups'].get.operationId").value("listModifierGroups"))
                .andExpect(jsonPath("$.paths['/api/manage/modifier-groups'].post.operationId")
                        .value("createModifierGroup"))
                .andExpect(jsonPath("$.paths['/api/manage/modifier-groups/{id}'].get.operationId")
                        .value("getModifierGroup"))
                .andExpect(jsonPath("$.paths['/api/manage/modifier-groups/{id}'].put.operationId")
                        .value("updateModifierGroup"))
                .andExpect(jsonPath("$.paths['/api/manage/modifier-groups/{id}'].delete.operationId")
                        .value("deleteModifierGroup"));
    }

    private static String group(Long dishId, String type, int min, int max, boolean required) {
        return group(dishId, type, min, max, required, "Выбор", 0);
    }

    private static String group(Long dishId, String type, int min, int max, boolean required, String nameRu,
            int sortOrder) {
        return """
                {"dishId": %d, "name": {"kg": "%s", "ru": "%s"}, "type": "%s", "minSelect": %d, "maxSelect": %d,
                 "required": %b, "sortOrder": %d}
                """.formatted(dishId, nameRu, nameRu, type, min, max, required, sortOrder);
    }

    private long addOption(long groupId, String nameRu, String priceDelta, int sortOrder) throws Exception {
        return createdId(send(post(OPTIONS), manager(kese), """
                {"groupId": %d, "name": {"kg": "%s", "ru": "%s"}, "priceDelta": "%s", "sortOrder": %d}
                """.formatted(groupId, nameRu, nameRu, priceDelta, sortOrder)).andExpect(status().isCreated()));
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

    private Long saveCategory(Long venueId) {
        Category category = new Category();
        category.setVenueId(venueId);
        category.setNameKg("Меню");
        category.setNameRu("Меню");
        return categoryRepository.save(category).getId();
    }

    private Long saveDish(Long venueId, Long categoryId, String name) {
        Dish dish = new Dish();
        dish.setVenueId(venueId);
        dish.setCategoryId(categoryId);
        dish.setNameKg(name);
        dish.setNameRu(name);
        dish.setPrice(new BigDecimal("150.00"));
        dish.setPrepMinutes(10);
        return dishRepository.save(dish).getId();
    }
}
