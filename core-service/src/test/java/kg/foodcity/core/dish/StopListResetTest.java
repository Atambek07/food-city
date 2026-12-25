package kg.foodcity.core.dish;

import static kg.foodcity.core.StaffTokens.manager;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalTime;
import kg.foodcity.core.TestClock;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.modifier.ModifierGroup;
import kg.foodcity.core.modifier.ModifierGroupRepository;
import kg.foodcity.core.modifier.ModifierOption;
import kg.foodcity.core.modifier.ModifierOptionRepository;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Тест сброса стоп-листа {@link StopListService#resetStopList()} (BK-07) на настоящем PostgreSQL. Время ставит
 * {@link TestClock}: «сегодня» — 25 декабря 2026, рабочий день начинается в 05:00 (настройка workday.start).
 * До каждого теста: плов и вариант «Пшённая» на стопе, лагман доступен, сброс за 24 декабря уже был.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClock.Config.class})
class StopListResetTest {

    private static final String MENU = "/api/venues/kese/menu";
    private static final String PLOV = "$.categories[0].dishes[0]";

    @Autowired
    StopListService stopListService;

    @Autowired
    TestClock clock;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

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

    Long kese;
    Long category;
    Long plov;
    Long lagman;
    Long millet;

    @BeforeEach
    void setUp() {
        cleanUp();
        // сотрудники других тестов ссылаются на точки — убираем их, чтобы пересоздать точки
        userRepository.deleteAll();
        venueRepository.deleteAll();
        kese = saveVenue();
        category = saveCategory(kese);
        plov = saveDish("Плов", false);
        lagman = saveDish("Лагман", true);
        millet = saveOption(saveGroup(plov), "Пшённая", false);
        setLastReset("2026-12-24");
        clock.setTime(LocalTime.of(4, 59));
    }

    // БД общая для всех тестов этого контекста: настройки возвращаем как в миграциях
    @AfterEach
    void cleanUp() {
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
        jdbc.update("UPDATE setting SET value = '05:00' WHERE key = 'workday.start'");
        jdbc.update("INSERT INTO setting (key, value) VALUES ('workday.last_reset', '1970-01-01') "
                + "ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value");
    }

    /** До 05:00 ещё идёт вчерашний рабочий день — за него сброс уже был: ничего не меняется. */
    @Test
    void beforeWorkdayStartNothingChanges() {
        assertThat(stopListService.resetStopList()).isFalse();

        assertThat(dish(plov).isAvailable()).isFalse();
        assertThat(option(millet).isAvailable()).isFalse();
        assertThat(lastReset()).isEqualTo("2026-12-24");
    }

    /**
     * Критерий карточки: resetStopList() в 05:00 возвращает всё в доступно. version меняется только у блюд, которые
     * были на стопе. Меню уже лежало в кэше — после сброса гость сразу видит плов и вариант доступными.
     */
    @Test
    void atWorkdayStartDishesAndOptionsAreAvailableAgainAndMenuShowsIt() throws Exception {
        mvc.perform(get(MENU))
                .andExpect(jsonPath(PLOV + ".available").value(false))
                .andExpect(jsonPath(PLOV + ".modifierGroups[0].options[0].available").value(false));
        clock.setTime(LocalTime.of(5, 0));

        assertThat(stopListService.resetStopList()).isTrue();

        assertThat(dish(plov).isAvailable()).isTrue();
        assertThat(dish(plov).getVersion()).isEqualTo(1);
        assertThat(dish(lagman).getVersion()).isZero();
        assertThat(option(millet).isAvailable()).isTrue();
        assertThat(lastReset()).isEqualTo("2026-12-25");
        mvc.perform(get(MENU))
                .andExpect(jsonPath(PLOV + ".id").value(plov))
                .andExpect(jsonPath(PLOV + ".available").value(true))
                .andExpect(jsonPath(PLOV + ".modifierGroups[0].options[0].available").value(true));
    }

    /** Сброс — один раз за рабочий день: плов, который повар снова поставил на стоп днём, стоит до утра. */
    @Test
    void secondCallInTheSameWorkdayDoesNothing() {
        clock.setTime(LocalTime.of(5, 0));
        assertThat(stopListService.resetStopList()).isTrue();
        putOnStop(plov);

        clock.setTime(LocalTime.of(5, 1));
        assertThat(stopListService.resetStopList()).isFalse();
        clock.setTime(LocalTime.of(23, 59));
        assertThat(stopListService.resetStopList()).isFalse();
        clock.set(TestClock.DAY.plusDays(1).atTime(4, 59));
        assertThat(stopListService.resetStopList()).isFalse();
        assertThat(dish(plov).isAvailable()).isFalse();

        // следующее утро — новый рабочий день
        clock.set(TestClock.DAY.plusDays(1).atTime(5, 0));
        assertThat(stopListService.resetStopList()).isTrue();
        assertThat(dish(plov).isAvailable()).isTrue();
        assertThat(lastReset()).isEqualTo("2026-12-26");
    }

    /** Сервис лежал несколько дней: пропущенный сброс догоняется один раз, сразу за сегодняшний день. */
    @Test
    void missedResetIsCaughtUpOnce() {
        setLastReset("2026-12-21");
        clock.setTime(LocalTime.of(14, 0));

        assertThat(stopListService.resetStopList()).isTrue();
        assertThat(lastReset()).isEqualTo("2026-12-25");
        assertThat(dish(plov).isAvailable()).isTrue();

        assertThat(stopListService.resetStopList()).isFalse();
    }

    /** Сброс тоже меняет version: менеджер с формой, открытой до сброса, получает 409 и не перетрёт его. */
    @Test
    void staleManagerFormAfterResetGets409() throws Exception {
        clock.setTime(LocalTime.of(5, 0));
        stopListService.resetStopList();

        mvc.perform(put("/api/manage/dishes/{id}", plov).with(manager(kese))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"categoryId": %d, "name": {"kg": "Палоо", "ru": "Плов"}, "price": 350,
                                 "prepMinutes": 20, "available": false, "version": 0}
                                """.formatted(category)))
                .andExpect(status().isConflict());
        assertThat(dish(plov).isAvailable()).isTrue();
    }

    /** Критерий карточки: время сброса — из настройки workday.start, а не из кода. */
    @Test
    void workdayStartComesFromSetting() {
        jdbc.update("UPDATE setting SET value = '06:30' WHERE key = 'workday.start'");

        clock.setTime(LocalTime.of(6, 29));
        assertThat(stopListService.resetStopList()).isFalse();
        clock.setTime(LocalTime.of(6, 30));
        assertThat(stopListService.resetStopList()).isTrue();
        assertThat(dish(plov).isAvailable()).isTrue();
    }

    /** Нет строки workday.last_reset — ошибка данных, а не «тихо никогда не сбрасывать». */
    @Test
    void missingLastResetRowIsAnError() {
        jdbc.update("DELETE FROM setting WHERE key = 'workday.last_reset'");
        clock.setTime(LocalTime.of(5, 0));

        assertThatThrownBy(() -> stopListService.resetStopList())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("workday.last_reset");
        assertThat(dish(plov).isAvailable()).isFalse();
    }

    private void putOnStop(Long dishId) {
        Dish dish = dish(dishId);
        dish.setAvailable(false);
        dishRepository.save(dish);
    }

    private void setLastReset(String date) {
        jdbc.update("UPDATE setting SET value = ? WHERE key = 'workday.last_reset'", date);
    }

    private String lastReset() {
        return jdbc.queryForObject("SELECT value FROM setting WHERE key = 'workday.last_reset'", String.class);
    }

    private Dish dish(Long id) {
        return dishRepository.findById(id).orElseThrow();
    }

    private ModifierOption option(Long id) {
        return optionRepository.findById(id).orElseThrow();
    }

    private Long saveVenue() {
        Venue venue = new Venue();
        venue.setSlug("kese");
        venue.setNameKg("KESE Чайкана");
        venue.setNameRu("KESE Чайкана");
        return venueRepository.save(venue).getId();
    }

    private Long saveCategory(Long venueId) {
        Category saved = new Category();
        saved.setVenueId(venueId);
        saved.setNameKg("Ысык тамактар");
        saved.setNameRu("Горячее");
        return categoryRepository.save(saved).getId();
    }

    private Long saveDish(String name, boolean available) {
        Dish dish = new Dish();
        dish.setVenueId(kese);
        dish.setCategoryId(category);
        dish.setNameKg(name);
        dish.setNameRu(name);
        dish.setPrice(new BigDecimal("350.00"));
        dish.setPrepMinutes(20);
        dish.setAvailable(available);
        return dishRepository.save(dish).getId();
    }

    private Long saveGroup(Long dishId) {
        ModifierGroup group = new ModifierGroup();
        group.setDishId(dishId);
        group.setNameKg("Күрүч");
        group.setNameRu("Рис");
        group.setType(ModifierType.SINGLE);
        group.setMinSelect(1);
        group.setMaxSelect(1);
        group.setRequired(true);
        return groupRepository.save(group).getId();
    }

    private Long saveOption(Long groupId, String name, boolean available) {
        ModifierOption option = new ModifierOption();
        option.setGroupId(groupId);
        option.setNameKg(name);
        option.setNameRu(name);
        option.setPriceDelta(new BigDecimal("0.00"));
        option.setAvailable(available);
        return optionRepository.save(option).getId();
    }
}
