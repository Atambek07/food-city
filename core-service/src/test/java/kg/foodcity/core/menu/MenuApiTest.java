package kg.foodcity.core.menu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static kg.foodcity.core.StaffTokens.manager;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalTime;
import kg.foodcity.core.TestClock;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.category.Station;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.modifier.ModifierGroup;
import kg.foodcity.core.modifier.ModifierGroupRepository;
import kg.foodcity.core.modifier.ModifierOption;
import kg.foodcity.core.modifier.ModifierOptionRepository;
import kg.foodcity.core.modifier.ModifierType;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueHours;
import kg.foodcity.core.venue.VenueHoursRepository;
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

/**
 * API-тест публичного меню: HTTP без токена → контроллер → сервис → настоящий PostgreSQL → JSON.
 * У KESE четыре категории (одна пустая) и блюда с модификаторами, у Tez Tez — своя пицца.
 * Меню кэшируется, поэтому здесь же проверяем, что изменения менеджера через API сразу видны в меню.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClock.Config.class})
class MenuApiTest {

    private static final String MENU = "/api/venues/kese/menu";

    @Autowired
    MockMvc mvc;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    DishRepository dishRepository;

    @Autowired
    ModifierGroupRepository groupRepository;

    @Autowired
    ModifierOptionRepository optionRepository;

    @Autowired
    AppUserRepository userRepository;

    @Autowired
    TestClock clock;

    @Autowired
    VenueHoursRepository hoursRepository;

    Long kese;
    Long hot;
    Long breakfast;
    Long drinks;
    Long desserts;
    Long lagman;
    Long manty;
    Long porridge;
    Long tea;
    Long choice;
    Long millet;

    @BeforeEach
    void setUp() {
        clock.setTime(LocalTime.of(12, 30));
        cleanUp();
        // сотрудники других тестов ссылаются на точки — убираем их, чтобы пересоздать точки
        userRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue("kese", "KESE Чайкана");
        Long tezTez = saveVenue("tez-tez", "Tez Tez Pizza");
        // KESE по ТЗ 24/7 — в меню открыта в любое время запуска теста (BK-08)
        saveRoundTheClock(kese);

        // категории создаём не в порядке меню: порядок должен прийти из sort_order, а не из id
        hot = saveCategory(kese, "Ысык тамактар", "Горячее", Station.HOT, 2);
        breakfast = saveCategory(kese, "Эртең мененки тамак", "Завтраки", Station.KITCHEN, 1);
        drinks = saveCategory(kese, "Суусундуктар", "Напитки", null, 1);
        desserts = saveCategory(kese, "Таттуулар", "Десерты", Station.COLD, 3);

        lagman = saveDish(kese, hot, "Лагман", "350", true);
        manty = saveDish(kese, hot, "Манты", "300", true);
        porridge = saveDish(kese, breakfast, "Каша", "150", true);
        tea = saveDish(kese, drinks, "Чай", "80", false);
        choice = saveGroup(porridge, "Выбор");
        saveOption(choice, "Рисовая", "0", 1);
        millet = saveOption(choice, "Пшённая", "20", 0);

        saveDish(tezTez, saveCategory(tezTez, "Пицца", "Пицца", Station.PIZZA, 0), "Пепперони", "650", true);
    }

    // БД общая для всех тестов: группы и варианты уходят вместе с блюдами (ON DELETE CASCADE)
    @AfterEach
    void cleanUp() {
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    /**
     * Критерий BK-07: завтрак 05:00–12:00 в 09:00 в меню есть, в 13:00 — нет (часы теста, Бишкек). Окно через
     * полночь 22:00–02:00 видно в 23:00. Меню между запросами лежит в кэше — расписание проверяется поверх него.
     */
    @Test
    void dishIsHiddenOutsideItsScheduleWindow() throws Exception {
        setWindow(porridge, LocalTime.of(5, 0), LocalTime.of(12, 0));
        setWindow(tea, LocalTime.of(22, 0), LocalTime.of(2, 0));

        clock.setTime(LocalTime.of(9, 0));
        mvc.perform(get(MENU))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[0].dishes[*].id").value(contains(porridge.intValue())))
                .andExpect(jsonPath("$.categories[0].dishes[0].availableFrom").value("05:00"))
                .andExpect(jsonPath("$.categories[1].dishes", hasSize(0)));

        clock.setTime(LocalTime.of(13, 0));
        mvc.perform(get(MENU))
                .andExpect(status().isOk())
                // категория «Завтраки» осталась, но без каши; горячее — весь день
                .andExpect(jsonPath("$.categories[0].id").value(breakfast))
                .andExpect(jsonPath("$.categories[0].dishes", hasSize(0)))
                .andExpect(jsonPath("$.categories[2].dishes[*].id").value(contains(lagman.intValue(), manty.intValue())));

        clock.setTime(LocalTime.of(23, 0));
        mvc.perform(get(MENU))
                .andExpect(jsonPath("$.categories[1].dishes[*].id").value(contains(tea.intValue())));
    }

    /** Критерий карточки: меню KESE одним запросом, категории по sort_order, блюда по id, без входа. */
    @Test
    void menuComesInOneRequestWithoutLoginInMenuOrder() throws Exception {
        mvc.perform(get(MENU))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.venue.id").value(kese))
                .andExpect(jsonPath("$.venue.slug").value("kese"))
                .andExpect(jsonPath("$.venue.name.ru").value("KESE Чайкана"))
                .andExpect(jsonPath("$.venue.isOpenNow").value(true))
                .andExpect(jsonPath("$.venue.hours", hasSize(7)))
                .andExpect(jsonPath("$.venue.hours[0].dayOfWeek").value(1))
                .andExpect(jsonPath("$.venue.hours[0].openTime").value("00:00"))
                .andExpect(jsonPath("$.venue.hours[0].closeTime").value("24:00"))
                .andExpect(jsonPath("$.combos", hasSize(0)))
                // sort_order 1, 1, 2, 3; при равном sort_order — по id (завтраки созданы раньше напитков)
                .andExpect(jsonPath("$.categories[*].id").value(contains(
                        breakfast.intValue(), drinks.intValue(), hot.intValue(), desserts.intValue())))
                .andExpect(jsonPath("$.categories[0].name.kg").value("Эртең мененки тамак"))
                .andExpect(jsonPath("$.categories[0].name.ru").value("Завтраки"))
                .andExpect(jsonPath("$.categories[0].venueId").value(kese))
                .andExpect(jsonPath("$.categories[0].station").value("KITCHEN"))
                .andExpect(jsonPath("$.categories[0].sortOrder").value(1))
                .andExpect(jsonPath("$.categories[1].station").doesNotExist())
                .andExpect(jsonPath("$.categories[2].dishes[*].id").value(contains(lagman.intValue(), manty.intValue())))
                .andExpect(jsonPath("$.categories[2].dishes[0].name.ru").value("Лагман"))
                .andExpect(jsonPath("$.categories[2].dishes[0].categoryId").value(hot))
                .andExpect(jsonPath("$.categories[2].dishes[0].price").value("350.00"))
                .andExpect(jsonPath("$.categories[2].dishes[0].version").value(0))
                .andExpect(jsonPath("$.categories[2].dishes[0].modifierGroups", hasSize(0)))
                // пустая категория приходит с dishes: [] — показывать ли её, решает фронт
                .andExpect(jsonPath("$.categories[3].dishes", hasSize(0)));
    }

    @Test
    void dishesCarryModifierGroupsWithOptionsInMenuOrder() throws Exception {
        mvc.perform(get(MENU))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[0].dishes[0].id").value(porridge))
                .andExpect(jsonPath("$.categories[0].dishes[0].modifierGroups", hasSize(1)))
                .andExpect(jsonPath("$.categories[0].dishes[0].modifierGroups[0].id").value(choice))
                .andExpect(jsonPath("$.categories[0].dishes[0].modifierGroups[0].type").value("SINGLE"))
                // варианты — по sort_order: пшённая (0) раньше рисовой (1)
                .andExpect(jsonPath("$.categories[0].dishes[0].modifierGroups[0].options[*].name.ru")
                        .value(contains("Пшённая", "Рисовая")))
                .andExpect(jsonPath("$.categories[0].dishes[0].modifierGroups[0].options[0].priceDelta")
                        .value("20.00"));
    }

    /** ТЗ: блюдо в стоп-листе в меню остаётся, но с available=false. */
    @Test
    void stopListDishStaysInMenuAsUnavailable() throws Exception {
        mvc.perform(get(MENU))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[1].dishes[0].id").value(tea))
                .andExpect(jsonPath("$.categories[1].dishes[0].available").value(false))
                .andExpect(jsonPath("$.categories[2].dishes[0].available").value(true));
    }

    /**
     * #116: обязательная группа без вариантов — блюдо в меню и в поиске недоступно (кнопка «В корзину» не сработала
     * бы); добавили вариант — снова доступно; вариант на стопе — опять нет. Флаг стоп-листа блюда не меняется.
     */
    @Test
    void dishWithRequiredGroupWithoutOptionsIsUnavailableUntilOptionIsAdded() throws Exception {
        Long sauce = saveGroup(lagman, "Соус");

        mvc.perform(get(MENU))
                .andExpect(jsonPath("$.categories[2].dishes[0].id").value(lagman))
                .andExpect(jsonPath("$.categories[2].dishes[0].available").value(false))
                .andExpect(jsonPath("$.categories[2].dishes[0].modifierGroups[0].id").value(sauce))
                .andExpect(jsonPath("$.categories[2].dishes[1].available").value(true));
        mvc.perform(get("/api/search").param("q", "Лагман"))
                .andExpect(jsonPath("$.items[0].id").value(lagman))
                .andExpect(jsonPath("$.items[0].available").value(false));

        String created = mvc.perform(post("/api/manage/modifier-options").with(manager(kese))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"groupId":%d,"name":{"kg":"Ачуу","ru":"Острый"},"priceDelta":"0"}""".formatted(sauce)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long spicy = ((Number) JsonPath.read(created, "$.id")).longValue();
        mvc.perform(get(MENU)).andExpect(jsonPath("$.categories[2].dishes[0].available").value(true));

        mvc.perform(patch("/api/manage/modifier-options/" + spicy + "/availability").with(manager(kese))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\": false}"))
                .andExpect(status().isOk());
        mvc.perform(get(MENU)).andExpect(jsonPath("$.categories[2].dishes[0].available").value(false));
        assertThat(dishRepository.findById(lagman).orElseThrow().isAvailable()).isTrue();
    }

    @Test
    void menuHasOnlyThisVenuesCategoriesAndDishes() throws Exception {
        mvc.perform(get(MENU))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories", hasSize(4)))
                .andExpect(jsonPath("$.categories[*].name.ru", not(hasItem("Пицца"))))
                .andExpect(jsonPath("$.categories[*].dishes[*].name.ru", not(hasItem("Пепперони"))));

        mvc.perform(get("/api/venues/tez-tez/menu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[*].dishes[*].name.ru").value(contains("Пепперони")));
    }

    @Test
    void unknownVenueIs404ProblemDetail() throws Exception {
        mvc.perform(get("/api/venues/no-such-venue/menu"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("/problems/not-found"))
                .andExpect(jsonPath("$.detail").value("Точка не найдена"));
    }

    /** Критерий карточки: изменил блюдо → меню сразу отдаёт новое (кэш точки сброшен после коммита). */
    @Test
    void changedDishIsInMenuRightAway() throws Exception {
        // первый запрос кладёт меню в кэш
        mvc.perform(get(MENU))
                .andExpect(jsonPath("$.categories[2].dishes[0].name.ru").value("Лагман"));

        mvc.perform(put("/api/manage/dishes/" + lagman).with(manager(kese)).contentType(MediaType.APPLICATION_JSON)
                        .content(dishJson(hot, "Лагман по-уйгурски", "390", 0)))
                .andExpect(status().isOk());

        mvc.perform(get(MENU))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[2].dishes[0].name.ru").value("Лагман по-уйгурски"))
                .andExpect(jsonPath("$.categories[2].dishes[0].price").value("390.00"))
                .andExpect(jsonPath("$.categories[2].dishes[0].version").value(1));
    }

    /** Кэш сбрасывают и категории, и модификаторы, и удаление блюда — всё, что гость видит в меню. */
    @Test
    void categoryModifierAndDeleteChangesAreInMenuRightAway() throws Exception {
        mvc.perform(get(MENU)).andExpect(jsonPath("$.categories", hasSize(4)));

        mvc.perform(post("/api/manage/categories").with(manager(kese)).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":{"kg":"Салаттар","ru":"Салаты"},"station":"COLD","sortOrder":0}"""))
                .andExpect(status().isCreated());
        mvc.perform(get(MENU))
                .andExpect(jsonPath("$.categories", hasSize(5)))
                .andExpect(jsonPath("$.categories[0].name.ru").value("Салаты"));

        mvc.perform(put("/api/manage/modifier-options/" + millet).with(manager(kese))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"groupId":%d,"name":{"kg":"Таруу","ru":"Пшённая"},"priceDelta":"25","available":false}"""
                                .formatted(choice)))
                .andExpect(status().isOk());
        mvc.perform(get(MENU))
                .andExpect(jsonPath("$.categories[1].dishes[0].modifierGroups[0].options[0].priceDelta").value("25.00"))
                .andExpect(jsonPath("$.categories[1].dishes[0].modifierGroups[0].options[0].available").value(false));

        mvc.perform(delete("/api/manage/dishes/" + manty).with(manager(kese)))
                .andExpect(status().isNoContent());
        mvc.perform(get(MENU))
                .andExpect(jsonPath("$.categories[3].dishes[*].id").value(contains(lagman.intValue())));
    }

    /** Запрос, который не прошёл (чужая точка → 403), ничего не меняет — и кэш меню остаётся верным. */
    @Test
    void rejectedChangeDoesNotChangeMenu() throws Exception {
        Long tezTez = venueRepository.findBySlug("tez-tez").orElseThrow().getId();
        mvc.perform(get(MENU)).andExpect(jsonPath("$.categories[2].dishes[0].name.ru").value("Лагман"));

        mvc.perform(put("/api/manage/dishes/" + lagman).with(manager(tezTez)).contentType(MediaType.APPLICATION_JSON)
                        .content(dishJson(hot, "Чужое имя", "1", 0)))
                .andExpect(status().isForbidden());

        mvc.perform(get(MENU))
                .andExpect(jsonPath("$.categories[2].dishes[0].name.ru").value("Лагман"))
                .andExpect(jsonPath("$.categories[2].dishes[0].price").value("350.00"));
    }

    @Test
    void operationIdMatchesFrontendContract() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/venues/{slug}/menu'].get.operationId").value("getVenueMenu"));
    }

    private static String dishJson(Long categoryId, String name, String price, long version) {
        return """
                {"categoryId":%d,"name":{"kg":"%s","ru":"%s"},"price":"%s","prepMinutes":15,"version":%d}"""
                .formatted(categoryId, name, name, price, version);
    }

    private void saveRoundTheClock(Long venueId) {
        for (short day = 1; day <= 7; day++) {
            VenueHours hours = new VenueHours();
            hours.setVenueId(venueId);
            hours.setDayOfWeek(day);
            hours.setOpenTime("00:00");
            hours.setCloseTime("24:00");
            hoursRepository.save(hours);
        }
    }

    private Long saveVenue(String slug, String name) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(name);
        venue.setNameRu(name);
        return venueRepository.save(venue).getId();
    }

    private Long saveCategory(Long venueId, String nameKg, String nameRu, Station station, int sortOrder) {
        Category category = new Category();
        category.setVenueId(venueId);
        category.setNameKg(nameKg);
        category.setNameRu(nameRu);
        category.setStation(station);
        category.setSortOrder(sortOrder);
        return categoryRepository.save(category).getId();
    }

    /** Окно расписания прямо в БД (мимо API): кэш этой точки ещё пуст, в тесте меню читается впервые после. */
    private void setWindow(Long dishId, LocalTime from, LocalTime to) {
        Dish dish = dishRepository.findById(dishId).orElseThrow();
        dish.setAvailableFrom(from);
        dish.setAvailableTo(to);
        dishRepository.save(dish);
    }

    private Long saveDish(Long venueId, Long categoryId, String name, String price, boolean available) {
        Dish dish = new Dish();
        dish.setVenueId(venueId);
        dish.setCategoryId(categoryId);
        dish.setNameKg(name);
        dish.setNameRu(name);
        dish.setPrice(new BigDecimal(price).setScale(2));
        dish.setPrepMinutes(10);
        dish.setAvailable(available);
        return dishRepository.save(dish).getId();
    }

    private Long saveGroup(Long dishId, String name) {
        ModifierGroup group = new ModifierGroup();
        group.setDishId(dishId);
        group.setNameKg(name);
        group.setNameRu(name);
        group.setType(ModifierType.SINGLE);
        group.setMinSelect(1);
        group.setMaxSelect(1);
        group.setRequired(true);
        return groupRepository.save(group).getId();
    }

    private Long saveOption(Long groupId, String name, String priceDelta, int sortOrder) {
        ModifierOption option = new ModifierOption();
        option.setGroupId(groupId);
        option.setNameKg(name);
        option.setNameRu(name);
        option.setPriceDelta(new BigDecimal(priceDelta).setScale(2));
        option.setSortOrder(sortOrder);
        return optionRepository.save(option).getId();
    }
}
