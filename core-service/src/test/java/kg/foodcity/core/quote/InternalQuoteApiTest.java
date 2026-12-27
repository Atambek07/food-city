package kg.foodcity.core.quote;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import kg.foodcity.core.hall.Hall;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.modifier.ModifierGroup;
import kg.foodcity.core.modifier.ModifierGroupRepository;
import kg.foodcity.core.modifier.ModifierOption;
import kg.foodcity.core.modifier.ModifierOptionRepository;
import kg.foodcity.core.modifier.ModifierType;
import kg.foodcity.core.table.DiningTable;
import kg.foodcity.core.table.DiningTableRepository;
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

/**
 * {@code POST /internal/quote} (AT-04b): HTTP с X-Internal-Key → сервис → настоящий PostgreSQL → JSON по контракту.
 * Сценарий С1: плов KESE, пицца Tez Tez с размером, чай Напитков с добавками, стол 1-07 на 1 этаже.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClock.Config.class})
class InternalQuoteApiTest {

    private static final String KEY = "test-only-internal-key";
    private static final String TOKEN = "q-1-07-token-abcdefghijklmnopqr";
    private static final String OFF_TOKEN = "q-1-08-off-abcdefghijklmnopqrst";
    /** Время берётся из at запроса, а не из часов сервиса. */
    private static final String AT = "2026-12-25T13:05:00+06:00";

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
    HallRepository hallRepository;
    @Autowired
    DiningTableRepository tableRepository;
    @Autowired
    AppUserRepository userRepository;
    @Autowired
    JdbcTemplate jdbc;

    Long kese;
    Long tezTez;
    Long plov;
    Long pizza;
    Long tea;
    Long honey;
    Long lemon;
    Long mint;
    Long small;
    Long big;

    @BeforeEach
    void setUp() {
        cleanUp();
        userRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue("kese", "KESE Чайкана");
        tezTez = saveVenue("tez-tez", "Tez Tez Pizza");
        Long drinks = saveVenue("drinks", "Напитки");
        plov = saveDish(kese, saveCategory(kese, Station.HOT), "Плов", "350", 10);
        pizza = saveDish(tezTez, saveCategory(tezTez, Station.PIZZA), "Пепперони", "590", 15);
        tea = saveDish(drinks, saveCategory(drinks, null), "Чай", "190", 3);
        Long extras = saveGroup(tea, "Добавки к чаю", ModifierType.MULTI, 0, 2, false);
        honey = saveOption(extras, "Мёд", "70", true, 1);
        lemon = saveOption(extras, "Лимон", "30", true, 2);
        mint = saveOption(extras, "Мята", "20", false, 3);
        Long sizes = saveGroup(pizza, "Размер", ModifierType.SINGLE, 1, 1, true);
        small = saveOption(sizes, "30 см", "0", true, 1);
        big = saveOption(sizes, "40 см", "200", true, 2);
        Hall hall = new Hall();
        hall.setNameKg("1-кабат");
        hall.setNameRu("1 этаж");
        hall.setFloor((short) 1);
        Long hallId = hallRepository.save(hall).getId();
        saveTable(hallId, "1-07", TOKEN, true);
        saveTable(hallId, "1-08", OFF_TOKEN, false);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM combo");
        tableRepository.deleteAll();
        hallRepository.deleteAll();
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    @Test
    void drinksGoToVenueOfFloorAndToKeseWithoutTable() throws Exception {
        Hall third = new Hall();
        third.setNameKg("3-кабат");
        third.setNameRu("3 этаж");
        third.setFloor((short) 3);
        saveTable(hallRepository.save(third).getId(), "3-01", "q-3-01-token-abcdefghijklmnopqr", true);

        // стол 3 этажа — напиток уходит в Tez Tez (бармен Tez Tez)
        quote("""
                {"at":"%s","tableQrToken":"q-3-01-token-abcdefghijklmnopqr","items":[{"dishId":%d,"qty":1}]}"""
                .formatted(AT, tea))
                .andExpect(jsonPath("$.items[0].venueId").value(tezTez))
                .andExpect(jsonPath("$.venues", hasSize(1)))
                .andExpect(jsonPath("$.venues[0].venueId").value(tezTez));
        // без стола («с собой», доставка) — бар 1 этажа → KESE
        quote("""
                {"at":"%s","items":[{"dishId":%d,"qty":1}]}""".formatted(AT, tea))
                .andExpect(jsonPath("$.items[0].venueId").value(kese));
    }

    @Test
    void c1SnapshotWithModifiersStationsVenuesAndTable() throws Exception {
        quote("""
                {"at":"%s","tableQrToken":"%s","items":[
                  {"dishId":%d,"qty":1},
                  {"dishId":%d,"qty":2,"optionIds":[%d]},
                  {"dishId":%d,"qty":1,"optionIds":[%d,%d]}]}"""
                .formatted(AT, TOKEN, plov, pizza, big, tea, lemon, honey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.items[0].index").value(0))
                .andExpect(jsonPath("$.items[0].dishId").value(plov))
                .andExpect(jsonPath("$.items[0].venueId").value(kese))
                .andExpect(jsonPath("$.items[0].name.ru").value("Плов"))
                .andExpect(jsonPath("$.items[0].station").value("HOT"))
                .andExpect(jsonPath("$.items[0].unitPrice").value("350.00"))
                .andExpect(jsonPath("$.items[0].prepMinutes").value(10))
                .andExpect(jsonPath("$.items[1].unitPrice").value("790.00"))
                .andExpect(jsonPath("$.items[1].modifiers[0].groupName.ru").value("Размер"))
                .andExpect(jsonPath("$.items[1].modifiers[0].optionName.ru").value("40 см"))
                .andExpect(jsonPath("$.items[1].modifiers[0].priceDelta").value("200.00"))
                // Напитки: цеха нет — бар выберет order по этажу стола; точка — KESE, бар 1 этажа (владелец 27.12)
                .andExpect(jsonPath("$.items[2].station").doesNotExist())
                .andExpect(jsonPath("$.items[2].venueId").value(kese))
                .andExpect(jsonPath("$.items[2].unitPrice").value("290.00"))
                // варианты — в порядке меню, а не в порядке выбора гостя
                .andExpect(jsonPath("$.items[2].modifiers[0].optionName.ru").value("Мёд"))
                .andExpect(jsonPath("$.items[2].modifiers[1].optionName.ru").value("Лимон"))
                // отдельной точки «Напитки» в заказе нет
                .andExpect(jsonPath("$.venues", hasSize(2)))
                .andExpect(jsonPath("$.venues[?(@.venueId == %d)].openAt".formatted(kese)).value(true))
                .andExpect(jsonPath("$.table.tableId").isNumber())
                .andExpect(jsonPath("$.table.number").value("1-07"))
                .andExpect(jsonPath("$.table.floor").value(1));
    }

    @Test
    void itemErrorsDoNotRejectTheWholeCart() throws Exception {
        Dish onStop = dishRepository.findById(plov).orElseThrow();
        onStop.setAvailable(false);
        dishRepository.save(onStop);

        quote("""
                {"at":"%s","items":[
                  {"dishId":%d,"qty":1},
                  {"dishId":999999,"qty":1},
                  {"dishId":%d,"qty":1},
                  {"dishId":%d,"qty":1,"optionIds":[%d]},
                  {"dishId":%d,"qty":1,"optionIds":[%d]},
                  {"dishId":%d,"qty":1,"optionIds":[%d,%d]},
                  {"dishId":%d,"qty":1,"optionIds":[%d,%d]},
                  {"dishId":%d,"qty":1,"optionIds":[%d]}]}"""
                .formatted(AT, plov, pizza, tea, mint, tea, big, pizza, big, big, pizza, big, small, tea, honey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors", hasSize(7)))
                .andExpect(jsonPath("$.errors[0].field").value("items[0]"))
                .andExpect(jsonPath("$.errors[0].message").value("Блюдо закончилось"))
                .andExpect(jsonPath("$.errors[1].message").value("Блюдо не найдено"))
                // обязательный размер пиццы не выбран
                .andExpect(jsonPath("$.errors[2].field").value("items[2]"))
                .andExpect(jsonPath("$.errors[2].message").value("Выберите в группе «Размер» не меньше 1"))
                .andExpect(jsonPath("$.errors[3].message").value("Вариант «Мята» закончился"))
                // вариант пиццы к чаю
                .andExpect(jsonPath("$.errors[4].message").value("Вариант не относится к этому блюду"))
                .andExpect(jsonPath("$.errors[5].message").value("Вариант выбран дважды"))
                .andExpect(jsonPath("$.errors[6].message").value("В группе «Размер» можно выбрать не больше 1"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].index").value(7))
                // точка блюда на стопе всё равно в venues
                .andExpect(jsonPath("$.venues[?(@.venueId == %d)]".formatted(kese)).exists())
                .andExpect(jsonPath("$.table").doesNotExist());
    }

    @Test
    void scheduleIsCheckedAtTheMomentOfTheOrderInBishkekTime() throws Exception {
        Dish breakfast = dishRepository.findById(plov).orElseThrow();
        breakfast.setAvailableFrom(LocalTime.of(5, 0));
        breakfast.setAvailableTo(LocalTime.of(12, 0));
        dishRepository.save(breakfast);
        String body = """
                {"at":"%s","items":[{"dishId":%d,"qty":1}]}""";

        quote(body.formatted("2026-12-26T09:00:00+06:00", plov)).andExpect(jsonPath("$.items", hasSize(1)));
        // 06:00 UTC = 12:00 Бишкек: конец окна не входит
        quote(body.formatted("2026-12-26T06:00:00Z", plov))
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.errors[0].message").value("Блюдо в это время не подаётся"));
    }

    @Test
    void pausedVenueIsReturnedClosedAndDisabledTableIsNotFound() throws Exception {
        Venue venue = venueRepository.findById(tezTez).orElseThrow();
        venue.setPaused(true);
        venueRepository.save(venue);

        quote("""
                {"at":"%s","tableQrToken":"%s","items":[
                  {"dishId":%d,"qty":1,"optionIds":[%d]}]}""".formatted(AT, OFF_TOKEN, pizza, big))
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.venues[0].openAt").value(false))
                .andExpect(jsonPath("$.table").doesNotExist());
    }

    /** AT-09b: часы точки (BK-08) — на момент at. Tez Tez 10:00–24:00: в 13:05 открыта, предзаказ на 02:00 — закрыта. */
    @Test
    void venueHoursAreCheckedAtTheMomentOfTheOrder() throws Exception {
        setHours(tezTez, "10:00", "24:00");
        String body = """
                {"at":"%s","items":[{"dishId":%d,"qty":1,"optionIds":[%d]}]}""";

        quote(body.formatted(AT, pizza, big)).andExpect(jsonPath("$.venues[0].openAt").value(true));
        quote(body.formatted("2026-12-26T02:00:00+06:00", pizza, big))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.venues[0].openAt").value(false));
        // 04:00 UTC = 10:00 Бишкек — уже открыта
        quote(body.formatted("2026-12-26T04:00:00Z", pizza, big)).andExpect(jsonPath("$.venues[0].openAt").value(true));
    }

    @Test
    void invalidBodyIs400AndKeyIsRequired() throws Exception {
        quote("""
                {"at":"%s","items":[]}""".formatted(AT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items"));
        quote("""
                {"items":[{"dishId":%d,"qty":0}]}""".formatted(plov))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/internal/quote").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"at\":\"%s\",\"items\":[{\"dishId\":%d,\"qty\":1}]}".formatted(AT, plov)))
                .andExpect(status().isForbidden());
    }

    /**
     * AT-14a: комбо «Пицца + напиток» Tez Tez за 700 — раскладывается на блюда с ценой комбо у первого и доплатой
     * варианта у своего блюда; ошибки — блюдо не из слота, слот пропущен, окно комбо закрыто.
     */
    @Test
    void comboIsSplitIntoDishesWithComboPriceOnTheFirst() throws Exception {
        Long drinkCategory = saveCategory(tezTez, null);
        Long cola = saveDish(tezTez, drinkCategory, "Кола", "120", 1);
        Long combo = jdbc.queryForObject("""
                INSERT INTO combo (venue_id, name_kg, name_ru, price, active_from, active_to)
                VALUES (?, 'Пицца + суусундук', 'Пицца + напиток', 700, '12:00', '15:00') RETURNING id""",
                Long.class, tezTez);
        Long pizzaSlot = jdbc.queryForObject("INSERT INTO combo_slot (combo_id, name_kg, name_ru, sort_order) "
                + "VALUES (?, 'Пицца', 'Пицца', 0) RETURNING id", Long.class, combo);
        Long drinkSlot = jdbc.queryForObject("INSERT INTO combo_slot (combo_id, name_kg, name_ru, sort_order) "
                + "VALUES (?, 'Суусундук', 'Напиток', 1) RETURNING id", Long.class, combo);
        jdbc.update("INSERT INTO combo_slot_dish (slot_id, dish_id) VALUES (?, ?), (?, ?)", pizzaSlot, pizza,
                drinkSlot, cola);
        String item = """
                {"comboId":%d,"qty":2,"comboItems":[{"dishId":%d,"optionIds":[%d]},{"dishId":%d}]}""";

        quote("""
                {"at":"%s","items":[%s]}""".formatted(AT, item.formatted(combo, pizza, big, cola)))
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].index").value(0))
                .andExpect(jsonPath("$.items[0].dishId").value(pizza))
                .andExpect(jsonPath("$.items[0].station").value("PIZZA"))
                // 700 комбо + 200 за 40 см
                .andExpect(jsonPath("$.items[0].unitPrice").value("900.00"))
                .andExpect(jsonPath("$.items[0].combo.comboId").value(combo))
                .andExpect(jsonPath("$.items[0].combo.name.ru").value("Пицца + напиток"))
                .andExpect(jsonPath("$.items[1].index").value(0))
                .andExpect(jsonPath("$.items[1].dishId").value(cola))
                .andExpect(jsonPath("$.items[1].unitPrice").value("0.00"))
                .andExpect(jsonPath("$.items[1].station").doesNotExist());

        quote("""
                {"at":"%s","items":[%s,%s,%s,{"dishId":%d,"comboId":%d,"qty":1}]}""".formatted(AT,
                item.formatted(combo, cola, big, pizza),
                "{\"comboId\":%d,\"qty\":1,\"comboItems\":[{\"dishId\":%d,\"optionIds\":[%d]}]}"
                        .formatted(combo, pizza, big),
                item.formatted(combo, pizza, small, cola).replace("\"qty\":2", "\"qty\":1"), plov, combo))
                .andExpect(status().isBadRequest());
        quote("""
                {"at":"%s","items":[%s,%s]}""".formatted(AT,
                item.formatted(combo, cola, big, pizza),
                "{\"comboId\":%d,\"qty\":1,\"comboItems\":[{\"dishId\":%d,\"optionIds\":[%d]}]}"
                        .formatted(combo, pizza, big)))
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.errors[0].message").value("Блюдо не входит в слот «Пицца»"))
                .andExpect(jsonPath("$.errors[1].message").value("Выберите по одному блюду в каждом слоте комбо"));
        quote("""
                {"at":"2026-12-25T16:00:00+06:00","items":[%s]}""".formatted(item.formatted(combo, pizza, big, cola)))
                .andExpect(jsonPath("$.errors[0].message").value("Комбо в это время недоступно"));
    }

    private ResultActions quote(String body) throws Exception {
        return mvc.perform(post("/internal/quote").header("X-Internal-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Точка 24/7 (как после миграции V8 BK-08): часы проверяет отдельный тест. */
    private Long saveVenue(String slug, String name) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(name);
        venue.setNameRu(name);
        Long id = venueRepository.save(venue).getId();
        setHours(id, "00:00", "24:00");
        return id;
    }

    private void setHours(Long venueId, String open, String close) {
        jdbc.update("DELETE FROM venue_hours WHERE venue_id = ?", venueId);
        for (int day = 1; day <= 7; day++) {
            jdbc.update("INSERT INTO venue_hours (venue_id, day_of_week, open_time, close_time) "
                    + "VALUES (?, ?, CAST(? AS time), CAST(? AS time))", venueId, day, open, close);
        }
    }

    private Long saveCategory(Long venueId, Station station) {
        Category category = new Category();
        category.setVenueId(venueId);
        category.setNameKg("Категория");
        category.setNameRu("Категория");
        category.setStation(station);
        return categoryRepository.save(category).getId();
    }

    private Long saveDish(Long venueId, Long categoryId, String name, String price, int prepMinutes) {
        Dish dish = new Dish();
        dish.setVenueId(venueId);
        dish.setCategoryId(categoryId);
        dish.setNameKg(name);
        dish.setNameRu(name);
        dish.setPrice(new BigDecimal(price).setScale(2));
        dish.setPrepMinutes(prepMinutes);
        dish.setAvailable(true);
        return dishRepository.save(dish).getId();
    }

    private Long saveGroup(Long dishId, String name, ModifierType type, int min, int max, boolean required) {
        ModifierGroup group = new ModifierGroup();
        group.setDishId(dishId);
        group.setNameKg(name);
        group.setNameRu(name);
        group.setType(type);
        group.setMinSelect(min);
        group.setMaxSelect(max);
        group.setRequired(required);
        return groupRepository.save(group).getId();
    }

    private Long saveOption(Long groupId, String name, String priceDelta, boolean available, int sortOrder) {
        ModifierOption option = new ModifierOption();
        option.setGroupId(groupId);
        option.setNameKg(name);
        option.setNameRu(name);
        option.setPriceDelta(new BigDecimal(priceDelta).setScale(2));
        option.setAvailable(available);
        option.setSortOrder(sortOrder);
        return optionRepository.save(option).getId();
    }

    private void saveTable(Long hallId, String number, String token, boolean active) {
        DiningTable table = new DiningTable();
        table.setHallId(hallId);
        table.setNumber(number);
        table.setCapacity(4);
        table.setQrToken(token);
        table.setActive(active);
        tableRepository.save(table);
    }
}
