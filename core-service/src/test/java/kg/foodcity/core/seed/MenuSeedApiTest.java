package kg.foodcity.core.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.category.Station;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.modifier.ModifierGroup;
import kg.foodcity.core.modifier.ModifierGroupRepository;
import kg.foodcity.core.modifier.ModifierOptionRepository;
import kg.foodcity.core.modifier.ModifierType;
import kg.foodcity.core.venue.VenueHoursRepository;
import kg.foodcity.core.venue.VenueRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Демо-меню на настоящих файлах {@code seed/menu/*.json} (BK-10): профиль demo-seed, загрузка при старте приложения
 * в свой PostgreSQL, потом проверка через публичное API. Ожидаемые числа — из таблицы Бегимай: KESE — 121 строка
 * минус 4 соуса, Напитки — 73 строки минус 6 добавок к чаю (соусы и добавки стали группами модификаторов).
 * Тест идёт в CI, поэтому опечатка в JSON ломает сборку, а не docker compose up.
 */
@SpringBootTest(properties = "app.seed.dir=../seed")
@ActiveProfiles("demo-seed")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MenuSeedApiTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    MenuSeedLoader loader;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    VenueHoursRepository hoursRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    DishRepository dishRepository;

    @Autowired
    ModifierGroupRepository groupRepository;

    @Autowired
    ModifierOptionRepository optionRepository;

    record Counts(int categories, int dishes, int groups, int options) {
    }

    private Long venueId(String slug) {
        return venueRepository.findBySlug(slug).orElseThrow().getId();
    }

    private Counts counts(String slug) {
        Long venueId = venueId(slug);
        List<Long> dishIds = dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(venueId).stream()
                .map(Dish::getId).toList();
        List<Long> groupIds = groupRepository.findAllByDishIdInOrderBySortOrderAscIdAsc(dishIds).stream()
                .map(ModifierGroup::getId).toList();
        return new Counts(categoryRepository.findAllByVenueIdOrderBySortOrderAscIdAsc(venueId).size(), dishIds.size(),
                groupIds.size(), optionRepository.findAllByGroupIdInOrderBySortOrderAscIdAsc(groupIds).size());
    }

    /** Цех каждой категории точки по её названию RU (у KESE и Tez Tez цех есть у всех категорий). */
    private Map<String, Station> stations(String slug) {
        return categoryRepository.findAllByVenueIdOrderBySortOrderAscIdAsc(venueId(slug)).stream()
                .collect(Collectors.toMap(Category::getNameRu, Category::getStation));
    }

    private List<String> week(String slug) {
        return hoursRepository.findByVenueIdOrderByDayOfWeekAsc(venueId(slug)).stream()
                .map(day -> day.getDayOfWeek() + " " + day.getOpenTime() + "–" + day.getCloseTime()).toList();
    }

    @Test
    void countsPerVenueMatchTheTable() {
        assertThat(venueRepository.count()).isEqualTo(3);
        assertThat(counts("kese")).isEqualTo(new Counts(12, 117, 8, 29));
        assertThat(counts("tez-tez")).isEqualTo(new Counts(9, 79, 1, 2));
        assertThat(counts("drinks")).isEqualTo(new Counts(10, 67, 34, 153));
    }

    @Test
    void secondStartAddsNothingAndKeepsManagerEdits() {
        Dish lagman = dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(venueId("kese")).stream()
                .filter(dish -> dish.getNameRu().equals("Лагман по-домашнему")).findFirst().orElseThrow();
        BigDecimal tablePrice = lagman.getPrice();
        lagman.setPrice(new BigDecimal("450.00"));
        dishRepository.save(lagman);
        try {
            loader.run(null);

            assertThat(venueRepository.count()).isEqualTo(3);
            assertThat(counts("kese")).isEqualTo(new Counts(12, 117, 8, 29));
            assertThat(counts("drinks")).isEqualTo(new Counts(10, 67, 34, 153));
            assertThat(dishRepository.findById(lagman.getId()).orElseThrow().getPrice()).isEqualByComparingTo("450");
        } finally {
            Dish edited = dishRepository.findById(lagman.getId()).orElseThrow();
            edited.setPrice(tablePrice);
            dishRepository.save(edited);
        }
    }

    @Test
    void stationsHoursAndPrepMinutesAsAgreed() {
        assertThat(stations("kese"))
                .containsEntry("Салаты", Station.COLD)
                .containsEntry("Шаурма и гамбургеры", Station.GRILL)
                .containsEntry("Хлебные изделия", Station.BAKERY)
                .containsEntry("Десерты", Station.BAKERY)
                .containsEntry("Завтраки", Station.HOT)
                .containsEntry("Вторые блюда · Вок", Station.HOT)
                .containsEntry("Блюда на компанию", Station.HOT);
        assertThat(stations("kese").values()).containsOnly(Station.HOT, Station.COLD, Station.GRILL, Station.BAKERY);
        assertThat(stations("tez-tez")).containsEntry("Пицца", Station.PIZZA).containsEntry("Салаты", Station.KITCHEN);
        assertThat(stations("tez-tez").values()).containsOnly(Station.PIZZA, Station.KITCHEN);
        assertThat(categoryRepository.findAllByVenueIdOrderBySortOrderAscIdAsc(venueId("drinks")))
                .extracting(Category::getStation).containsOnlyNulls();

        // ТЗ §1: KESE и Напитки 24/7, Tez Tez 10:00–24:00 каждый день
        assertThat(week("kese")).containsExactly("1 00:00–24:00", "2 00:00–24:00", "3 00:00–24:00",
                "4 00:00–24:00", "5 00:00–24:00", "6 00:00–24:00", "7 00:00–24:00");
        assertThat(week("tez-tez")).containsExactly("1 10:00–24:00", "2 10:00–24:00", "3 10:00–24:00",
                "4 10:00–24:00", "5 10:00–24:00", "6 10:00–24:00", "7 10:00–24:00");
        assertThat(week("drinks")).hasSize(7).allMatch(day -> day.endsWith(" 00:00–24:00"));

        Map<String, Integer> prep = dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(venueId("kese")).stream()
                .collect(Collectors.toMap(Dish::getNameRu, Dish::getPrepMinutes, (a, b) -> a));
        assertThat(prep).containsEntry("Оливье", 10).containsEntry("Плов ташкентский", 20)
                .containsEntry("Фирменный плов", 90).containsEntry("Медовик", 10);
        assertThat(dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(venueId("drinks")))
                .extracting(Dish::getPrepMinutes).containsOnly(5);
    }

    @Test
    void everyGroupFollowsManagerFormRules() {
        List<Long> dishIds = dishRepository.findAll().stream().map(Dish::getId).toList();
        assertThat(groupRepository.findAllByDishIdInOrderBySortOrderAscIdAsc(dishIds)).hasSize(43).allSatisfy(group -> {
            if (group.getType() == ModifierType.SINGLE) {
                assertThat(group.getMaxSelect()).isEqualTo(1);
            }
            assertThat(group.getMinSelect()).isLessThanOrEqualTo(group.getMaxSelect());
            if (group.isRequired()) {
                assertThat(group.getMinSelect()).isGreaterThanOrEqualTo(1);
            }
        });
    }

    @Test
    void guestSeesThreeVenuesInOrder() throws Exception {
        mvc.perform(get("/api/venues"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].slug", contains("kese", "tez-tez", "drinks")))
                .andExpect(jsonPath("$[0].name.kg", is("KESE Чайканасы")))
                .andExpect(jsonPath("$[0].name.ru", is("KESE Чайкана")))
                .andExpect(jsonPath("$[2].name.kg", is("Суусундуктар")))
                .andExpect(jsonPath("$[2].name.ru", is("Напитки")));
    }

    @Test
    void keseMenuHasCategoriesDishesAndModifiersInKgAndRu() throws Exception {
        String porridge = "$.categories[*].dishes[?(@.name.ru == 'Каши')]";
        String boorsok = "$.categories[*].dishes[?(@.name.ru == 'Боорсоки')]";
        String shawarma = "$.categories[*].dishes[?(@.name.ru == 'Шаурма с курицей')]";
        mvc.perform(get("/api/venues/kese/menu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories", hasSize(12)))
                .andExpect(jsonPath("$.categories[0].name.kg", is("ЭРТЕҢ МЕНЕНКИ ТАМАКТАР")))
                .andExpect(jsonPath("$.categories[0].name.ru", is("Завтраки")))
                .andExpect(jsonPath("$.categories[0].dishes", hasSize(12)))
                .andExpect(jsonPath("$.categories[0].dishes[0].name.kg", is("Коюлтулган сүт менен куймак")))
                .andExpect(jsonPath("$.categories[0].dishes[0].weight", is("145 г")))
                .andExpect(jsonPath("$.categories[*].name.ru", hasItems("Салаты", "Шаурма и гамбургеры", "Десерты")))
                // соусы — не категория, а добавка к шаурме и гамбургерам
                .andExpect(jsonPath("$.categories[?(@.name.ru == 'Соусы')]", hasSize(0)))
                // ТЗ: «Каша: рисовая/пшённая/овсяная» — SINGLE, без доплаты
                .andExpect(jsonPath(porridge + ".modifierGroups[0].name.kg", contains("Ботко")))
                .andExpect(jsonPath(porridge + ".modifierGroups[0].type", contains("SINGLE")))
                .andExpect(jsonPath(porridge + ".modifierGroups[0].required", contains(true)))
                .andExpect(jsonPath(porridge + ".modifierGroups[0].options[*].name.ru",
                        contains("рисовая", "пшённая", "овсяная")))
                .andExpect(jsonPath(porridge + ".modifierGroups[0].options[*].priceDelta",
                        contains("0.00", "0.00", "0.00")))
                // ТЗ: «Боорсоки: 200 г / 1 кг» (110/450) — SINGLE, +340
                .andExpect(jsonPath(boorsok + ".price", contains("110.00")))
                .andExpect(jsonPath(boorsok + ".modifierGroups[0].options[*].name.ru", contains("200 г", "1 кг")))
                .andExpect(jsonPath(boorsok + ".modifierGroups[0].options[*].priceDelta", contains("0.00", "340.00")))
                .andExpect(jsonPath(shawarma + ".modifierGroups[0].name.ru", contains("Соусы")))
                .andExpect(jsonPath(shawarma + ".modifierGroups[0].type", contains("MULTI")))
                .andExpect(jsonPath(shawarma + ".modifierGroups[0].minSelect", contains(0)))
                .andExpect(jsonPath(shawarma + ".modifierGroups[0].options[*].name.ru",
                        contains("Сырный", "Чесночный", "Кетчуп", "Барбекю")))
                .andExpect(jsonPath(shawarma + ".modifierGroups[0].options[*].priceDelta",
                        contains("50.00", "50.00", "50.00", "60.00")));
    }

    @Test
    void drinksHaveLemonadeVolumeAndTeaAddons() throws Exception {
        String mojito = "$.categories[*].dishes[?(@.name.ru == 'Мохито классический')]";
        String blackTea = "$.categories[*].dishes[?(@.name.ru == 'Чай черный')]";
        String teas = "$.categories[?(@.name.ru == 'Чаи')].dishes[*]";
        mvc.perform(get("/api/venues/drinks/menu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories", hasSize(10)))
                .andExpect(jsonPath("$.categories[*].station", everyItem(is((Object) null))))
                // ТЗ: лимонад 400 мл / 1 л (230/390) — SINGLE, +160
                .andExpect(jsonPath(mojito + ".price", contains("230.00")))
                .andExpect(jsonPath(mojito + ".modifierGroups[0].name.ru", contains("Объём")))
                .andExpect(jsonPath(mojito + ".modifierGroups[0].options[*].priceDelta", contains("0.00", "160.00")))
                // добавки к чаю — по таблице (варенье +60), MULTI, необязательные, у всех 21 чая
                .andExpect(jsonPath(teas, hasSize(21)))
                .andExpect(jsonPath(teas + ".modifierGroups[0].name.ru", everyItem(is("Добавки к чаю"))))
                .andExpect(jsonPath(blackTea + ".modifierGroups[0].name.kg", contains("Чайга кошумчалар")))
                .andExpect(jsonPath(blackTea + ".modifierGroups[0].type", contains("MULTI")))
                .andExpect(jsonPath(blackTea + ".modifierGroups[0].required", contains(false)))
                .andExpect(jsonPath(blackTea + ".modifierGroups[0].maxSelect", contains(6)))
                .andExpect(jsonPath(blackTea + ".modifierGroups[0].options[*].name.ru",
                        contains("Мята", "Мёд", "Варенье", "Лимон", "Имбирь", "Молоко")))
                .andExpect(jsonPath(blackTea + ".modifierGroups[0].options[*].priceDelta",
                        contains("30.00", "70.00", "60.00", "80.00", "70.00", "60.00")))
                // айс-ти — не горячий чай, добавок нет
                .andExpect(jsonPath("$.categories[?(@.name.ru == 'Айс-ти')].dishes[*].modifierGroups[*]", hasSize(0)));
    }

    @Test
    void searchFindsLagman() throws Exception {
        mvc.perform(get("/api/search").param("q", "лагман"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].name.ru", hasItems("Лагман по-домашнему", "Босо лагман", "Гуйру лагман")));
    }
}
