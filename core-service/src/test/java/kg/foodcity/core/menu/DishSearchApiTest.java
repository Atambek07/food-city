package kg.foodcity.core.menu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import kg.foodcity.core.TestClock;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.dish.DishSchedule;
import kg.foodcity.core.modifier.ModifierGroup;
import kg.foodcity.core.modifier.ModifierGroupRepository;
import kg.foodcity.core.modifier.ModifierType;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/**
 * API-тест поиска {@code GET /api/search}: без токена, по обеим точкам, настоящий PostgreSQL.
 * Tez Tez «временно закрыта» — её блюда всё равно ищутся (решение по BK-06).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClock.Config.class})
class DishSearchApiTest {

    private static final String URL = "/api/search";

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
    AppUserRepository userRepository;

    @Autowired
    TestClock clock;

    Long kese;
    Long keseMenu;
    Long lagman;
    Long spicyLagman;
    Long porridge;
    Long tea;
    Long combo;
    Long pizza;

    @BeforeEach
    void setUp() {
        clock.setTime(LocalTime.of(12, 30));
        cleanUp();
        // сотрудники других тестов ссылаются на точки — убираем их, чтобы пересоздать точки
        userRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue("kese", false);
        Long tezTez = saveVenue("tez-tez", true);
        keseMenu = saveCategory(kese);

        lagman = saveDish(kese, keseMenu, "Лагман", "Лагман", List.of(), true);
        spicyLagman = saveDish(kese, keseMenu, "Ачуу лагман", "Острый лагман", List.of("spicy"), true);
        porridge = saveDish(kese, keseMenu, "Күрүч боткосу", "Рисовая каша", List.of("vegetarian"), true);
        tea = saveDish(kese, keseMenu, "Бал менен чай", "Чай с мёдом", List.of("vegetarian"), false);
        combo = saveDish(kese, keseMenu, "Комбо 50% арзан", "Комбо со скидкой 50%", List.of(), true);
        pizza = saveDish(tezTez, saveCategory(tezTez), "Ачуу жашылча пиццасы", "Острая овощная пицца",
                List.of("spicy", "vegetarian"), true);
        saveGroup(pizza);
    }

    // БД общая для всех тестов: группы уходят вместе с блюдами (ON DELETE CASCADE)
    @AfterEach
    void cleanUp() {
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    /** Критерий карточки: по русскому названию, в любом регистре. */
    @Test
    void findsByRussianNameInAnyCase() throws Exception {
        mvc.perform(get(URL).param("q", "ЛАГМАН"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(contains(lagman.intValue(), spicyLagman.intValue())))
                .andExpect(jsonPath("$.items[1].name.ru").value("Острый лагман"))
                .andExpect(jsonPath("$.items[1].tags").value(contains("spicy")))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    /** Критерий карточки: по кыргызскому названию, в любом регистре (кыргызская буква Ү тоже). */
    @Test
    void findsByKyrgyzNameInAnyCaseInBothVenues() throws Exception {
        mvc.perform(get(URL).param("q", "КҮРҮЧ"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(contains(porridge.intValue())));

        // «ачуу» есть и в KESE, и в закрытой на паузу Tez Tez
        mvc.perform(get(URL).param("q", "Ачуу"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(contains(spicyLagman.intValue(), pizza.intValue())))
                .andExpect(jsonPath("$.items[1].venueId").value(venueRepository.findBySlug("tez-tez").orElseThrow().getId()));
    }

    /** Решение Атамбека: у блюда должны быть все теги из фильтра. */
    @Test
    void tagFilterNeedsAllTags() throws Exception {
        mvc.perform(get(URL).param("tags", "spicy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(contains(spicyLagman.intValue(), pizza.intValue())));

        mvc.perform(get(URL).param("tags", "spicy,vegetarian"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(contains(pizza.intValue())));

        // тот же фильтр повтором параметра: tags=spicy&tags=vegetarian
        mvc.perform(get(URL).param("tags", "spicy").param("tags", "vegetarian"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(contains(pizza.intValue())));

        mvc.perform(get(URL).param("tags", "halal"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.totalPages").value(0))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    /** Текст и теги вместе; блюдо из стоп-листа находится, но с available=false. */
    @Test
    void textAndTagsTogetherAndStopListDishIsFoundAsUnavailable() throws Exception {
        mvc.perform(get(URL).param("q", "чай").param("tags", "vegetarian"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(contains(tea.intValue())))
                .andExpect(jsonPath("$.items[0].available").value(false));
    }

    /** % и _ в тексте — обычные символы, а не «что угодно». */
    @Test
    void likeWildcardsInTextAreSearchedLiterally() throws Exception {
        mvc.perform(get(URL).param("q", "%"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(contains(combo.intValue())));

        mvc.perform(get(URL).param("q", "_"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void withoutParamsReturnsAllDishesOfAllVenuesWithModifiers() throws Exception {
        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(contains(lagman.intValue(), spicyLagman.intValue(),
                        porridge.intValue(), tea.intValue(), combo.intValue(), pizza.intValue())))
                .andExpect(jsonPath("$.items[5].price").value("650.00"))
                .andExpect(jsonPath("$.items[5].modifierGroups", hasSize(1)))
                .andExpect(jsonPath("$.items[5].modifierGroups[0].name.ru").value("Борт"))
                .andExpect(jsonPath("$.items[0].modifierGroups", hasSize(0)));
    }

    /** Критерий карточки: 20 блюд на страницу, страницы с 0, порядок по id. */
    @Test
    void resultsArePagedByTwentyFromPageZero() throws Exception {
        List<Long> samsa = new ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            samsa.add(saveDish(kese, keseMenu, "Самса " + i, "Самса " + i, List.of(), true));
        }

        mvc.perform(get(URL).param("q", "самса"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(20)))
                .andExpect(jsonPath("$.items[0].id").value(samsa.get(0)))
                .andExpect(jsonPath("$.items[19].id").value(samsa.get(19)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.totalElements").value(25));

        mvc.perform(get(URL).param("q", "самса").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(5)))
                .andExpect(jsonPath("$.items[0].id").value(samsa.get(20)))
                .andExpect(jsonPath("$.page").value(1));

        mvc.perform(get(URL).param("q", "самса").param("page", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(25));
    }

    /** Контракт: page < 0 или q длиннее 100 → 400 ProblemDetail. */
    @Test
    void wrongParamsAre400() throws Exception {
        mvc.perform(get(URL).param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.errors[0].message").value("Номер страницы — с 0"));

        mvc.perform(get(URL).param("q", "а".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"))
                .andExpect(jsonPath("$.errors[0].message").value("Текст поиска — не длиннее 100 символов"));

        mvc.perform(get(URL).param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("/problems/validation"));

        // такой сдвиг не влез бы в int: 400, а не 500
        mvc.perform(get(URL).param("page", String.valueOf(MenuController.MAX_PAGE + 1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("Слишком большой номер страницы"));
    }

    @Test
    void boundaryParamsAreAccepted() throws Exception {
        mvc.perform(get(URL).param("q", "а".repeat(100)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)));

        mvc.perform(get(URL).param("page", String.valueOf(MenuController.MAX_PAGE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(6));
    }

    /**
     * BK-07: блюдо вне окна расписания поиск не находит, и {@code totalElements} его не считает. Окно в поиске
     * проверяет SQL, а в меню — Java ({@link DishSchedule}): здесь сверяем, что для всех видов окон и в любое время
     * суток (границы, полночь, одна граница, пустое окно) SQL отвечает так же, как Java-правило.
     */
    @Test
    void searchHidesDishesOutsideScheduleWithTheSameRuleAsMenu() throws Exception {
        LocalTime[][] windows = {
                {null, null}, {t("05:00"), t("12:00")}, {t("22:00"), t("02:00")},
                {t("18:00"), null}, {null, t("12:00")}, {t("10:00"), t("10:00")}};
        for (int i = 0; i < windows.length; i++) {
            Long id = saveDish(kese, keseMenu, "Терезе " + i, "Окно " + i, List.of(), true);
            Dish dish = dishRepository.findById(id).orElseThrow();
            dish.setAvailableFrom(windows[i][0]);
            dish.setAvailableTo(windows[i][1]);
            dishRepository.save(dish);
        }

        for (String time : List.of("00:00", "01:59", "02:00", "04:59", "05:00", "09:00", "10:00", "11:59", "12:00",
                "13:00", "17:59", "18:00", "21:59", "22:00", "23:00", "23:59")) {
            LocalTime now = t(time);
            clock.setTime(now);
            List<String> expected = new ArrayList<>();
            for (int i = 0; i < windows.length; i++) {
                if (DishSchedule.isVisibleAt(windows[i][0], windows[i][1], now)) {
                    expected.add("Окно " + i);
                }
            }

            String body = mvc.perform(get(URL).param("q", "окно"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            List<String> found = JsonPath.read(body, "$.items[*].name.ru");
            int total = JsonPath.read(body, "$.totalElements");
            assertThat(found).as("в %s", time).isEqualTo(expected);
            assertThat(total).as("totalElements в %s", time)
                    .isEqualTo(expected.size());
        }
    }

    @Test
    void operationIdMatchesFrontendContract() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/search'].get.operationId").value("searchDishes"));
    }

    private Long saveVenue(String slug, boolean paused) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(slug);
        venue.setNameRu(slug);
        venue.setPaused(paused);
        return venueRepository.save(venue).getId();
    }

    private Long saveCategory(Long venueId) {
        Category category = new Category();
        category.setVenueId(venueId);
        category.setNameKg("Меню");
        category.setNameRu("Меню");
        return categoryRepository.save(category).getId();
    }

    private static LocalTime t(String time) {
        return LocalTime.parse(time);
    }

    private Long saveDish(Long venueId, Long categoryId, String nameKg, String nameRu, List<String> tags,
            boolean available) {
        Dish dish = new Dish();
        dish.setVenueId(venueId);
        dish.setCategoryId(categoryId);
        dish.setNameKg(nameKg);
        dish.setNameRu(nameRu);
        dish.setPrice(new BigDecimal(venueId.equals(kese) ? "350.00" : "650.00"));
        dish.setPrepMinutes(10);
        dish.setTags(new ArrayList<>(tags));
        dish.setAvailable(available);
        return dishRepository.save(dish).getId();
    }

    private void saveGroup(Long dishId) {
        ModifierGroup group = new ModifierGroup();
        group.setDishId(dishId);
        group.setNameKg("Борт");
        group.setNameRu("Борт");
        group.setType(ModifierType.SINGLE);
        group.setMinSelect(0);
        group.setMaxSelect(1);
        groupRepository.save(group);
    }
}
