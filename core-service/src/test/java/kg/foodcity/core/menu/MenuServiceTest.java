package kg.foodcity.core.menu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import kg.foodcity.core.TestClock;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.category.Station;
import kg.foodcity.core.combo.ComboRepository;
import kg.foodcity.core.combo.dto.ComboResponse;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.dish.dto.DishResponse;
import kg.foodcity.core.common.PageResponse;
import kg.foodcity.core.menu.dto.MenuCategoryResponse;
import kg.foodcity.core.menu.dto.MenuResponse;
import kg.foodcity.core.modifier.ModifierLoader;
import kg.foodcity.core.modifier.ModifierType;
import kg.foodcity.core.modifier.dto.ModifierGroupResponse;
import kg.foodcity.core.modifier.dto.ModifierOptionResponse;
import kg.foodcity.core.venue.VenueService;
import kg.foodcity.core.venue.dto.VenueResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

/** Unit-тест меню и поиска: без Spring и БД. Сборка меню по местам, шаблон поиска и фильтр тегов. */
@ExtendWith(MockitoExtension.class)
class MenuServiceTest {

    static final long KESE = 1L;

    @Mock
    VenueService venueService;

    @Mock
    CategoryRepository categoryRepository;

    @Mock
    DishRepository dishRepository;

    @Mock
    ModifierLoader modifierLoader;

    // по умолчанию комбо нет (mock отдаёт пустой список)
    @Mock
    ComboRepository comboRepository;

    // настоящий кэш в памяти (как в приложении), а не mock: проверяем, что второй запрос не идёт в БД
    @Spy
    MenuCache menuCache = new MenuCache(new ConcurrentMapCacheManager());

    // часы, на которых тест сам ставит «сейчас» (по умолчанию 12:30 по Бишкеку)
    @Spy
    TestClock clock = new TestClock();

    @InjectMocks
    MenuService menuService;

    @Test
    void dishesGoToTheirCategoriesInRepositoryOrderWithModifiers() {
        when(venueService.findBySlug("kese")).thenReturn(venue());
        when(categoryRepository.findAllByVenueIdOrderBySortOrderAscIdAsc(KESE))
                .thenReturn(List.of(category(20L, "Завтраки"), category(10L, "Горячее"), category(30L, "Десерты")));
        // репозиторий отдаёт блюда по категории, затем по id
        when(dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(KESE))
                .thenReturn(List.of(dish(101L, 10L, "Лагман"), dish(105L, 10L, "Манты"), dish(102L, 20L, "Каша")));
        ModifierGroupResponse choice = new ModifierGroupResponse(7L, 102L, new LocalizedText("Тандоо", "Выбор"),
                ModifierType.SINGLE, 1, 1, true, 0, List.of());
        when(modifierLoader.forDishes(List.of(101L, 105L, 102L))).thenReturn(Map.of(102L, List.of(choice)));

        MenuResponse menu = menuService.findBySlug("kese");

        assertThat(menu.venue().slug()).isEqualTo("kese");
        assertThat(menu.combos()).isEmpty();
        // порядок категорий — как из репозитория (sort_order), пустая категория остаётся с dishes: []
        assertThat(menu.categories()).extracting(MenuCategoryResponse::id).containsExactly(20L, 10L, 30L);
        assertThat(menu.categories().get(0).dishes()).extracting(DishResponse::id).containsExactly(102L);
        assertThat(menu.categories().get(1).dishes()).extracting(DishResponse::id).containsExactly(101L, 105L);
        assertThat(menu.categories().get(2).dishes()).isEmpty();
        assertThat(menu.categories().get(0).dishes().get(0).modifierGroups()).containsExactly(choice);
        assertThat(menu.categories().get(1).dishes().get(0).modifierGroups()).isEmpty();
        assertThat(menu.categories().get(1).name()).isEqualTo(new LocalizedText("Горячее kg", "Горячее"));
        assertThat(menu.categories().get(1).station()).isEqualTo(Station.HOT);
    }

    @Test
    void secondMenuRequestComesFromCacheButVenueIsReadEveryTime() {
        when(venueService.findBySlug("kese")).thenReturn(venue());
        when(categoryRepository.findAllByVenueIdOrderBySortOrderAscIdAsc(KESE)).thenReturn(List.of(category(10L, "Горячее")));
        when(dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(KESE)).thenReturn(List.of(dish(101L, 10L, "Лагман")));
        when(modifierLoader.forDishes(List.of(101L))).thenReturn(Map.of());

        MenuResponse first = menuService.findBySlug("kese");
        MenuResponse second = menuService.findBySlug("kese");

        assertThat(second.categories()).isEqualTo(first.categories());
        // категории и блюда читались один раз, точка (isOpenNow зависит от времени) — оба раза
        verify(categoryRepository, times(1)).findAllByVenueIdOrderBySortOrderAscIdAsc(KESE);
        verify(dishRepository, times(1)).findAllByVenueIdOrderByCategoryIdAscIdAsc(KESE);
        verify(venueService, times(2)).findBySlug("kese");

        // меню изменилось (вне транзакции кэш сбрасывается сразу) → следующий запрос снова читает БД
        menuCache.evictAfterCommit(KESE);
        menuService.findBySlug("kese");
        verify(categoryRepository, times(2)).findAllByVenueIdOrderBySortOrderAscIdAsc(KESE);
    }

    @Test
    void venueWithoutCategoriesHasEmptyMenu() {
        when(venueService.findBySlug("kese")).thenReturn(venue());
        when(categoryRepository.findAllByVenueIdOrderBySortOrderAscIdAsc(KESE)).thenReturn(List.of());
        when(dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(KESE)).thenReturn(List.of());
        when(modifierLoader.forDishes(any())).thenReturn(Map.of());

        MenuResponse menu = menuService.findBySlug("kese");

        assertThat(menu.categories()).isEmpty();
        assertThat(menu.combos()).isEmpty();
    }

    /**
     * Критерий BK-07: завтрак 05:00–12:00 в 09:00 виден, в 13:00 нет. Фильтр идёт поверх кэша: меню из БД
     * читается один раз, а видимость считается на каждый запрос. Опустевшая категория остаётся с dishes: [].
     */
    @Test
    void dishOutsideItsScheduleIsHiddenOnEveryRequestOverCache() {
        when(venueService.findBySlug("kese")).thenReturn(venue());
        when(categoryRepository.findAllByVenueIdOrderBySortOrderAscIdAsc(KESE))
                .thenReturn(List.of(category(20L, "Завтраки"), category(10L, "Горячее")));
        Dish porridge = dish(102L, 20L, "Каша");
        porridge.setAvailableFrom(LocalTime.of(5, 0));
        porridge.setAvailableTo(LocalTime.of(12, 0));
        when(dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(KESE))
                .thenReturn(List.of(dish(101L, 10L, "Лагман"), porridge));
        when(modifierLoader.forDishes(any())).thenReturn(Map.of());

        clock.setTime(LocalTime.of(9, 0));
        MenuResponse morning = menuService.findBySlug("kese");
        clock.setTime(LocalTime.of(13, 0));
        MenuResponse afternoon = menuService.findBySlug("kese");

        assertThat(morning.categories().get(0).dishes()).extracting(DishResponse::id).containsExactly(102L);
        assertThat(morning.categories().get(1).dishes()).extracting(DishResponse::id).containsExactly(101L);
        assertThat(afternoon.categories()).extracting(MenuCategoryResponse::id).containsExactly(20L, 10L);
        assertThat(afternoon.categories().get(0).dishes()).isEmpty();
        assertThat(afternoon.categories().get(1).dishes()).extracting(DishResponse::id).containsExactly(101L);
        verify(dishRepository, times(1)).findAllByVenueIdOrderByCategoryIdAscIdAsc(KESE);
    }

    @Test
    void unknownSlugIsNotFoundAndMenuIsNotLoaded() {
        when(venueService.findBySlug("nope")).thenThrow(new NotFoundException("Точка не найдена"));

        assertThatThrownBy(() -> menuService.findBySlug("nope"))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Точка не найдена");
        verifyNoInteractions(categoryRepository, dishRepository, modifierLoader);
    }

    @Test
    void searchEscapesLikeCharactersCleansTagsAndAddsModifiers() {
        Dish lagman = dish(101L, 10L, "Лагман");
        when(dishRepository.search(any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(lagman), PageRequest.of(2, MenuService.PAGE_SIZE), 41));
        ModifierGroupResponse extras = new ModifierGroupResponse(7L, 101L, new LocalizedText("Кошумча", "Добавки"),
                ModifierType.MULTI, 0, 2, false, 0, List.of());
        when(modifierLoader.forDishes(List.of(101L))).thenReturn(Map.of(101L, List.of(extras)));

        PageResponse<DishResponse> result = menuService.search("  50%_\\ ", Arrays.asList(" spicy ", "", "spicy", "vegetarian"), 2);

        // % и _ ищутся как обычные символы; пробелы по краям, пустые теги и повторы отброшены
        verify(dishRepository).search("%50\\%\\_\\\\%", "spicy,vegetarian", LocalTime.of(12, 30),
                PageRequest.of(2, 20));
        assertThat(result.page()).isEqualTo(2);
        assertThat(result.totalElements()).isEqualTo(41);
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.items()).extracting(DishResponse::id).containsExactly(101L);
        assertThat(result.items().get(0).modifierGroups()).containsExactly(extras);
    }

    @Test
    void searchWithoutTextAndTagsMatchesAllDishes() {
        when(dishRepository.search(any(), any(), any(), any())).thenReturn(Page.empty(PageRequest.of(0, 20)));
        when(modifierLoader.forDishes(List.of())).thenReturn(Map.of());
        clock.setTime(LocalTime.of(7, 15));

        PageResponse<DishResponse> result = menuService.search(null, null, 0);

        // время для окна расписания — из часов (Бишкек), а не из системы
        verify(dishRepository).search("%%", "", LocalTime.of(7, 15), PageRequest.of(0, 20));
        assertThat(result.items()).isEmpty();
        assertThat(result.totalPages()).isZero();
        assertThat(result.totalElements()).isZero();
    }

    @Test
    void blankTextIsNoNameFilter() {
        assertThat(MenuService.containsPattern("   ")).isEqualTo("%%");
        assertThat(MenuService.containsPattern(" Лагман ")).isEqualTo("%Лагман%");
        assertThat(MenuService.tagFilter(List.of(" ", ""))).isEmpty();
    }

    /** #116: в каждой группе должно набираться minSelect вариантов не на стопе — как в расчёте корзины. */
    @Test
    void modifiersCanBeChosenOnlyIfEveryGroupHasEnoughAvailableOptions() {
        assertThat(MenuService.canChooseModifiers(List.of())).isTrue();
        assertThat(MenuService.canChooseModifiers(List.of(group(1, 1)))).as("обязательная без вариантов").isFalse();
        assertThat(MenuService.canChooseModifiers(List.of(group(1, 1, false)))).as("единственный на стопе").isFalse();
        assertThat(MenuService.canChooseModifiers(List.of(group(1, 1, false, true)))).isTrue();
        assertThat(MenuService.canChooseModifiers(List.of(group(2, 2, true, false)))).as("нужно 2, доступен 1").isFalse();
        assertThat(MenuService.canChooseModifiers(List.of(group(0, 2)))).as("необязательная без вариантов").isTrue();
        assertThat(MenuService.canChooseModifiers(List.of(group(0, 2), group(1, 1)))).as("одна из групп").isFalse();
    }

    @Test
    void dishWithUnchoosableGroupIsUnavailableInMenuAndSearchButStopFlagStays() {
        Dish lagman = dish(101L, 10L, "Лагман");
        Dish manty = dish(105L, 10L, "Манты");
        ModifierGroupResponse empty = group(1, 1);
        ModifierGroupResponse ok = group(1, 1, true);
        when(venueService.findBySlug("kese")).thenReturn(venue());
        when(categoryRepository.findAllByVenueIdOrderBySortOrderAscIdAsc(KESE)).thenReturn(List.of(category(10L, "Горячее")));
        when(dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(KESE)).thenReturn(List.of(lagman, manty));
        when(modifierLoader.forDishes(List.of(101L, 105L))).thenReturn(Map.of(101L, List.of(empty), 105L, List.of(ok)));

        List<DishResponse> dishes = menuService.findBySlug("kese").categories().get(0).dishes();

        assertThat(dishes).extracting(DishResponse::id, DishResponse::available)
                .containsExactly(tuple(101L, false), tuple(105L, true));
        // остальное в карточке то же: группы видны, чтобы было понятно, почему блюдо недоступно
        assertThat(dishes.get(0).modifierGroups()).containsExactly(empty);
        assertThat(dishes.get(0)).usingRecursiveComparison().ignoringFields("available")
                .isEqualTo(DishResponse.from(lagman, List.of(empty)));
        // флаг стоп-листа в БД не трогаем
        assertThat(lagman.isAvailable()).isTrue();

        when(dishRepository.search(any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(lagman), PageRequest.of(0, MenuService.PAGE_SIZE), 1));
        when(modifierLoader.forDishes(List.of(101L))).thenReturn(Map.of(101L, List.of(empty)));
        assertThat(menuService.search("Лагман", List.of(), 0).items().get(0).available()).isFalse();
    }

    /** Группа с minSelect и вариантами: true — вариант доступен, false — на стопе. */
    private static ModifierGroupResponse group(int minSelect, int maxSelect, boolean... available) {
        List<ModifierOptionResponse> options = new ArrayList<>();
        for (int i = 0; i < available.length; i++) {
            options.add(new ModifierOptionResponse((long) i + 1, 7L, new LocalizedText("Вариант", "Вариант"),
                    BigDecimal.ZERO, available[i], i));
        }
        return new ModifierGroupResponse(7L, 101L, new LocalizedText("Соус", "Соус"), ModifierType.SINGLE, minSelect,
                maxSelect, minSelect > 0, 0, options);
    }

    private static VenueResponse venue() {
        return new VenueResponse(KESE, "kese", new LocalizedText("KESE", "KESE"), null, null, null,
                false, true, 0, BigDecimal.ZERO, 0, List.of());
    }

    private static Category category(Long id, String name) {
        Category category = new Category();
        ReflectionTestUtils.setField(category, "id", id);
        category.setVenueId(KESE);
        category.setNameKg(name + " kg");
        category.setNameRu(name);
        category.setStation(Station.HOT);
        return category;
    }

    private static Dish dish(Long id, Long categoryId, String name) {
        Dish dish = new Dish();
        ReflectionTestUtils.setField(dish, "id", id);
        dish.setVenueId(KESE);
        dish.setCategoryId(categoryId);
        dish.setNameKg(name);
        dish.setNameRu(name);
        dish.setPrice(new BigDecimal("350.00"));
        return dish;
    }

    /** AT-14a: комбо видно в своём окне; блюда на стопе и вне меню убираются из слота; пустой слот прячет комбо. */
    @Test
    void combosAreFilteredByWindowAndOrderableDishes() {
        DishResponse pizza = DishResponse.from(dish(201L, 10L, "Пицца"), List.of());
        Dish colaOnStop = dish(301L, 10L, "Кола");
        colaOnStop.setAvailable(false);
        DishResponse cola = DishResponse.from(colaOnStop, List.of());
        DishResponse tea = DishResponse.from(dish(302L, 10L, "Чай"), List.of());
        List<MenuCategoryResponse> visible = List.of(
                new MenuCategoryResponse(10L, KESE, new LocalizedText("a", "a"), null, 0, List.of(pizza, cola, tea)));
        ComboResponse.Slot pizzas = new ComboResponse.Slot(1L, new LocalizedText("П", "Пицца"), 0, List.of(201L));
        ComboResponse.Slot drinks = new ComboResponse.Slot(2L, new LocalizedText("Н", "Напиток"), 1, List.of(301L, 302L));
        ComboResponse.Slot onlyCola = new ComboResponse.Slot(3L, new LocalizedText("Н", "Напиток"), 1, List.of(301L));
        ComboResponse lunch = new ComboResponse(1L, KESE, new LocalizedText("Л", "Ланч"), new BigDecimal("700.00"),
                LocalTime.of(12, 0), LocalTime.of(15, 0), null, List.of(pizzas, drinks));
        ComboResponse colaCombo = new ComboResponse(2L, KESE, new LocalizedText("К", "С колой"),
                new BigDecimal("650.00"), null, null, null, List.of(pizzas, onlyCola));

        List<ComboResponse> at13 = MenuService.visibleCombos(List.of(lunch, colaCombo), visible, LocalTime.of(13, 0));
        assertThat(at13).extracting(ComboResponse::id).containsExactly(1L);
        assertThat(at13.getFirst().slots().get(1).dishIds()).containsExactly(302L);
        assertThat(MenuService.visibleCombos(List.of(lunch), visible, LocalTime.of(15, 0))).isEmpty();
    }
}
