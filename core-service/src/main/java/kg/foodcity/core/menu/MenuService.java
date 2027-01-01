package kg.foodcity.core.menu;

import java.time.Clock;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.combo.ComboRepository;
import kg.foodcity.core.combo.dto.ComboResponse;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.dish.DishSchedule;
import kg.foodcity.core.dish.dto.DishResponse;
import kg.foodcity.core.common.PageResponse;
import kg.foodcity.core.menu.dto.MenuCategoryResponse;
import kg.foodcity.core.menu.dto.MenuResponse;
import kg.foodcity.core.modifier.ModifierLoader;
import kg.foodcity.core.modifier.dto.ModifierGroupResponse;
import kg.foodcity.core.modifier.dto.ModifierOptionResponse;
import kg.foodcity.core.venue.VenueService;
import kg.foodcity.core.venue.dto.VenueResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Публичное меню точки и поиск блюд для гостя (ТЗ §6.2): без входа.
 * <p>
 * Меню собирается пачками, а не по запросу на блюдо (нет N+1): точка, её часы работы (BK-08), категории, блюда,
 * группы, варианты — 6 запросов к БД при любом числе блюд, а из кэша — 2 (точка и её часы). Поиск — тоже пачками:
 * страница блюд, затем их модификаторы; поиск не кэшируем — вариантов запросов слишком много.
 * <p>
 * Блюдо вне своего окна расписания ({@link DishSchedule}, BK-07) гость не видит ни в меню, ни в поиске. «Сейчас» —
 * из бина {@link Clock} (Asia/Bishkek), чтобы тест мог подставить своё время.
 */
@Service
@Transactional(readOnly = true)
public class MenuService {

    /** Блюд на странице поиска (подтвердил Атамбек, BK-06). */
    public static final int PAGE_SIZE = 20;

    private final VenueService venueService;
    private final CategoryRepository categoryRepository;
    private final DishRepository dishRepository;
    private final ModifierLoader modifierLoader;
    private final MenuCache menuCache;
    private final ComboRepository comboRepository;
    private final Clock clock;

    public MenuService(VenueService venueService, CategoryRepository categoryRepository,
            DishRepository dishRepository, ModifierLoader modifierLoader, MenuCache menuCache,
            ComboRepository comboRepository, Clock clock) {
        this.venueService = venueService;
        this.categoryRepository = categoryRepository;
        this.dishRepository = dishRepository;
        this.modifierLoader = modifierLoader;
        this.menuCache = menuCache;
        this.comboRepository = comboRepository;
        this.clock = clock;
    }

    /**
     * Меню точки по slug из адреса. Нет такой точки → 404. Блюда в стоп-листе остаются, с available=false;
     * блюда вне своего окна расписания не отдаются. Точка читается каждый раз (её isOpenNow зависит от времени),
     * категории с блюдами — из кэша {@link MenuCache}, а расписание проверяется поверх кэша.
     */
    public MenuResponse findBySlug(String slug) {
        VenueResponse venue = venueService.findBySlug(slug);
        List<MenuCategoryResponse> categories = menuCache.get(venue.id(), () -> load(venue.id()));
        List<ComboResponse> combos = menuCache.getCombos(venue.id(), () -> comboRepository.findByVenue(venue.id()));
        LocalTime now = LocalTime.now(clock);
        List<MenuCategoryResponse> visible = visibleAt(categories, now);
        return new MenuResponse(venue, visible, visibleCombos(combos, visible, now));
    }

    /**
     * Поиск по всем точкам, в том числе на паузе: текст в названии KG или RU (без учёта регистра) и все теги
     * из фильтра. Блюда в стоп-листе тоже находятся — с available=false; блюда вне своего окна расписания — нет
     * (это условие в SQL, поэтому {@code totalElements} и страницы считаются без них). Порядок — по id: страницы
     * не «прыгают».
     *
     * @param q    текст поиска; пусто или null — без условия по названию
     * @param tags коды тегов ({@code spicy}, {@code vegetarian}); пустые значения и повторы отбрасываем
     * @param page номер страницы с 0 (проверен в контроллере)
     */
    public PageResponse<DishResponse> search(String q, List<String> tags, int page) {
        Page<Dish> found = dishRepository.search(containsPattern(q), tagFilter(tags), LocalTime.now(clock),
                PageRequest.of(page, PAGE_SIZE));
        Map<Long, List<ModifierGroupResponse>> groups =
                modifierLoader.forDishes(found.getContent().stream().map(Dish::getId).toList());
        List<DishResponse> items = found.getContent().stream()
                .map(dish -> forGuest(dish, groups.getOrDefault(dish.getId(), List.of())))
                .toList();
        return PageResponse.of(found, items);
    }

    /**
     * Текст гостя → шаблон LIKE «содержит». {@code %} и {@code _} в LIKE — особые символы (любая строка, любой
     * символ), поэтому экранируем их: «50%» ищет именно «50%», а не всё подряд.
     */
    static String containsPattern(String q) {
        String text = q == null ? "" : q.strip();
        return "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    /** Теги → строка через запятую для {@code string_to_array} в запросе; без тегов — пустая строка. */
    static String tagFilter(List<String> tags) {
        if (tags == null) {
            return "";
        }
        return tags.stream().map(String::strip).filter(tag -> !tag.isEmpty()).distinct()
                .collect(Collectors.joining(","));
    }

    /**
     * Комбо, которые гость может заказать в момент {@code now} (AT-14a): окно комбо открыто (правило как у блюда),
     * в слотах остаются только видимые и доступные блюда; слот без блюд прячет всё комбо.
     */
    static List<ComboResponse> visibleCombos(List<ComboResponse> combos, List<MenuCategoryResponse> visible,
            LocalTime now) {
        Set<Long> orderable = visible.stream().flatMap(category -> category.dishes().stream())
                .filter(DishResponse::available).map(DishResponse::id).collect(Collectors.toSet());
        return combos.stream()
                .filter(combo -> DishSchedule.isVisibleAt(combo.activeFrom(), combo.activeTo(), now))
                .map(combo -> combo.withSlots(combo.slots().stream()
                        .map(slot -> slot.withDishIds(slot.dishIds().stream().filter(orderable::contains).toList()))
                        .toList()))
                .filter(combo -> !combo.slots().isEmpty()
                        && combo.slots().stream().noneMatch(slot -> slot.dishIds().isEmpty()))
                .toList();
    }

    /**
     * Блюдо, как его видит гость (#116). Если в какой-то группе модификаторов не набрать minSelect доступных
     * вариантов (группу создали, а варианты не добавили; последний вариант удалили или поставили на стоп), расчёт
     * корзины всё равно ответит «Выберите в группе … не меньше …». Такое блюдо показываем недоступным, как блюдо на
     * стопе: гость не нажмёт «В корзину» впустую. Флаг стоп-листа в БД не меняется — менеджер доделает группу, и
     * блюдо вернётся в меню само.
     */
    static DishResponse forGuest(Dish dish, List<ModifierGroupResponse> groups) {
        DishResponse response = DishResponse.from(dish, groups);
        return response.available() && !canChooseModifiers(groups) ? response.unavailable() : response;
    }

    /**
     * В каждой группе есть хотя бы minSelect вариантов не на стопе — то же правило, что проверяет
     * {@code QuoteService.pickModifiers} при расчёте корзины.
     */
    static boolean canChooseModifiers(List<ModifierGroupResponse> groups) {
        return groups.stream().allMatch(group ->
                group.options().stream().filter(ModifierOptionResponse::available).count() >= group.minSelect());
    }

    /** Категории точки (sort_order, id) → их блюда (id) → группы модификаторов с вариантами. */
    private List<MenuCategoryResponse> load(Long venueId) {
        List<Category> categories = categoryRepository.findAllByVenueIdOrderBySortOrderAscIdAsc(venueId);
        List<Dish> dishes = dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(venueId);
        Map<Long, List<ModifierGroupResponse>> groups =
                modifierLoader.forDishes(dishes.stream().map(Dish::getId).toList());
        // LinkedHashMap и toList сохраняют порядок из запроса: внутри категории блюда остаются по id
        Map<Long, List<DishResponse>> dishesByCategory = dishes.stream()
                .map(dish -> forGuest(dish, groups.getOrDefault(dish.getId(), List.of())))
                .collect(Collectors.groupingBy(DishResponse::categoryId, LinkedHashMap::new, Collectors.toList()));
        return categories.stream()
                .map(category -> MenuCategoryResponse.from(category,
                        dishesByCategory.getOrDefault(category.getId(), List.of())))
                .toList();
    }

    /**
     * Что из меню гость видит в момент {@code now}: блюдо вне своего окна расписания (например, завтрак 05:00–12:00
     * в 13:00) убираем. Фильтр идёт поверх кэша на каждый запрос, потому что зависит от времени. Категория, в
     * которой ничего не осталось, приходит с {@code dishes: []} — как пустая категория.
     */
    static List<MenuCategoryResponse> visibleAt(List<MenuCategoryResponse> categories, LocalTime now) {
        return categories.stream()
                .map(category -> new MenuCategoryResponse(category.id(), category.venueId(), category.name(),
                        category.station(), category.sortOrder(), category.dishes().stream()
                                .filter(dish -> DishSchedule.isVisibleAt(dish.availableFrom(), dish.availableTo(), now))
                                .toList()))
                .toList();
    }
}
