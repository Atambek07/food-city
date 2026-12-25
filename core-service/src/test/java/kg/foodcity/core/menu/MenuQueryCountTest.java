package kg.foodcity.core.menu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.modifier.ModifierGroup;
import kg.foodcity.core.modifier.ModifierGroupRepository;
import kg.foodcity.core.modifier.ModifierOption;
import kg.foodcity.core.modifier.ModifierOptionRepository;
import kg.foodcity.core.modifier.ModifierType;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueRepository;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Критерий карточки «меню без N+1»: считаем SQL-запросы одного GET меню через статистику Hibernate.
 * Если бы модификаторы грузились по запросу на блюдо, на 10 блюдах запросов стало бы больше, чем на одном.
 * <p>
 * Статистика включена только здесь (свойство ниже), поэтому у теста свой контекст Spring и своя БД.
 */
@SpringBootTest(properties = {
        "spring.jpa.properties.hibernate.generate_statistics=true",
        // без этого Hibernate печатает метрики после каждой сессии и засоряет лог
        "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=WARN"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MenuQueryCountTest {

    /** Меню с нуля: точка, её часы (BK-08), категории, блюда, группы модификаторов, варианты — по запросу на каждое. */
    static final long MENU_QUERIES = 6;

    @Autowired
    MockMvc mvc;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    @Autowired
    CacheManager cacheManager;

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

    Long kese;
    Long hot;
    Long cold;

    @BeforeEach
    void setUp() {
        cleanUp();
        venueRepository.deleteAll();
        Venue venue = new Venue();
        venue.setSlug("kese");
        venue.setNameKg("KESE");
        venue.setNameRu("KESE");
        kese = venueRepository.save(venue).getId();
        hot = saveCategory("Горячее", 1);
        cold = saveCategory("Холодное", 2);
    }

    @AfterEach
    void cleanUp() {
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    @Test
    void menuQueryCountDoesNotGrowWithNumberOfDishes() throws Exception {
        addDishesWithModifiers(1);
        long withOneDish = countMenuQueries(1);

        addDishesWithModifiers(9);
        long withTenDishes = countMenuQueries(10);

        assertThat(withOneDish).isEqualTo(MENU_QUERIES);
        assertThat(withTenDishes).isEqualTo(withOneDish);
    }

    /** Повторный запрос берёт категории, блюда и модификаторы из кэша: в БД — только точка и её часы. */
    @Test
    void repeatedMenuRequestReadsOnlyVenueFromDatabase() throws Exception {
        addDishesWithModifiers(10);
        assertThat(countMenuQueries(10)).isEqualTo(MENU_QUERIES);

        Statistics statistics = statistics();
        statistics.clear();
        mvc.perform(get("/api/venues/kese/menu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[*].dishes[*]", hasSize(10)));

        assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
    }

    /**
     * Сколько SQL-запросов (prepared statements) ушло в БД за один GET меню, собранного с нуля.
     * Блюда тест кладёт прямо в репозиторий, мимо сервисов, поэтому кэш меню перед подсчётом очищаем сам.
     */
    private long countMenuQueries(int expectedDishes) throws Exception {
        cacheManager.getCache(MenuCache.NAME).clear();
        Statistics statistics = statistics();
        statistics.clear();
        mvc.perform(get("/api/venues/kese/menu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories[*].dishes[*]", hasSize(expectedDishes)))
                .andExpect(jsonPath("$.categories[*].dishes[*].modifierGroups[*].options[*]",
                        hasSize(expectedDishes * 2)));
        return statistics.getPrepareStatementCount();
    }

    private Statistics statistics() {
        return entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    /** Блюда поровну в две категории, у каждого — группа с двумя вариантами. */
    private void addDishesWithModifiers(int count) {
        for (int i = 0; i < count; i++) {
            Dish dish = new Dish();
            dish.setVenueId(kese);
            dish.setCategoryId(i % 2 == 0 ? hot : cold);
            dish.setNameKg("Блюдо");
            dish.setNameRu("Блюдо");
            dish.setPrice(new BigDecimal("100.00"));
            dish.setPrepMinutes(10);
            Long dishId = dishRepository.save(dish).getId();

            ModifierGroup group = new ModifierGroup();
            group.setDishId(dishId);
            group.setNameKg("Добавки");
            group.setNameRu("Добавки");
            group.setType(ModifierType.MULTI);
            group.setMinSelect(0);
            group.setMaxSelect(2);
            Long groupId = groupRepository.save(group).getId();
            saveOption(groupId, "Сыр");
            saveOption(groupId, "Соус");
        }
    }

    private Long saveCategory(String name, int sortOrder) {
        Category category = new Category();
        category.setVenueId(kese);
        category.setNameKg(name);
        category.setNameRu(name);
        category.setSortOrder(sortOrder);
        return categoryRepository.save(category).getId();
    }

    private void saveOption(Long groupId, String name) {
        ModifierOption option = new ModifierOption();
        option.setGroupId(groupId);
        option.setNameKg(name);
        option.setNameRu(name);
        option.setPriceDelta(new BigDecimal("30.00"));
        optionRepository.save(option);
    }
}
