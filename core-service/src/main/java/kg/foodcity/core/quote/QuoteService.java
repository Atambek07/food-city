package kg.foodcity.core.quote;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.dish.DishSchedule;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.modifier.ModifierLoader;
import kg.foodcity.core.modifier.dto.ModifierGroupResponse;
import kg.foodcity.core.modifier.dto.ModifierOptionResponse;
import kg.foodcity.core.quote.dto.InternalQuoteRequest;
import kg.foodcity.core.quote.dto.InternalQuoteRequest.CartItem;
import kg.foodcity.core.quote.dto.InternalQuoteResponse;
import kg.foodcity.core.quote.dto.InternalQuoteResponse.QuotedItem;
import kg.foodcity.core.quote.dto.InternalQuoteResponse.QuotedModifier;
import kg.foodcity.core.quote.dto.InternalQuoteResponse.QuotedTable;
import kg.foodcity.core.quote.dto.InternalQuoteResponse.QuotedVenue;
import kg.foodcity.core.table.DiningTable;
import kg.foodcity.core.table.DiningTableRepository;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Расчёт корзины для order-service (ТЗ §6.3, §8; AT-04b): цены из БД, модификаторы по правилам группы, стоп-лист
 * блюда и варианта, расписание блюда в момент {@code at} (Бишкек), «временно закрыто» точки и стол из QR.
 * <p>
 * Корзина целиком не отклоняется: ошибка позиции — в {@code errors} с полем {@code items[i]}, позиция в ответ не
 * попадает. Точка каждого найденного блюда есть в {@code venues}, даже закрытая, — «точка закрыта» пишет order.
 * Данные читаются пачками: число запросов не зависит от размера корзины.
 */
@Service
@Transactional(readOnly = true)
public class QuoteService {

    private final DishRepository dishRepository;
    private final CategoryRepository categoryRepository;
    private final VenueRepository venueRepository;
    private final ModifierLoader modifierLoader;
    private final DiningTableRepository tableRepository;
    private final HallRepository hallRepository;
    private final Clock clock;

    public QuoteService(DishRepository dishRepository, CategoryRepository categoryRepository,
            VenueRepository venueRepository, ModifierLoader modifierLoader, DiningTableRepository tableRepository,
            HallRepository hallRepository, Clock clock) {
        this.dishRepository = dishRepository;
        this.categoryRepository = categoryRepository;
        this.venueRepository = venueRepository;
        this.modifierLoader = modifierLoader;
        this.tableRepository = tableRepository;
        this.hallRepository = hallRepository;
        this.clock = clock;
    }

    public InternalQuoteResponse quote(InternalQuoteRequest request) {
        List<CartItem> cart = request.items();
        Map<Long, Dish> dishes = byId(dishRepository.findAllById(ids(cart.stream().map(CartItem::dishId))), Dish::getId);
        Map<Long, Category> categories = byId(categoryRepository.findAllById(
                ids(dishes.values().stream().map(Dish::getCategoryId))), Category::getId);
        Map<Long, Venue> venues = byId(venueRepository.findAllById(
                ids(dishes.values().stream().map(Dish::getVenueId))), Venue::getId);
        Map<Long, List<ModifierGroupResponse>> groups = modifierLoader.forDishes(dishes.keySet());
        // расписание — по времени суток Бишкека в момент at (у предзаказа это его время, а не «сейчас»)
        LocalTime at = request.at().atZoneSameInstant(clock.getZone()).toLocalTime();

        List<QuotedItem> items = new ArrayList<>();
        List<FieldError> errors = new ArrayList<>();
        for (int i = 0; i < cart.size(); i++) {
            CartItem item = cart.get(i);
            Dish dish = dishes.get(item.dishId());
            String error = dish == null ? "Блюдо не найдено" : dishError(dish, at);
            List<QuotedModifier> modifiers = new ArrayList<>();
            if (error == null) {
                error = pickModifiers(groups.getOrDefault(dish.getId(), List.of()), item.optionIds(), modifiers);
            }
            if (error != null) {
                errors.add(new FieldError("items[" + i + "]", error));
                continue;
            }
            BigDecimal unitPrice = modifiers.stream().map(QuotedModifier::priceDelta)
                    .reduce(dish.getPrice(), BigDecimal::add);
            items.add(new QuotedItem(i, dish.getId(), dish.getVenueId(),
                    new LocalizedText(dish.getNameKg(), dish.getNameRu()),
                    categories.get(dish.getCategoryId()).getStation(), unitPrice, dish.getPrepMinutes(), modifiers));
        }
        List<QuotedVenue> quotedVenues = venues.values().stream()
                .map(venue -> new QuotedVenue(venue.getId(), new LocalizedText(venue.getNameKg(), venue.getNameRu()),
                        isOpen(venue)))
                .toList();
        return new InternalQuoteResponse(items, quotedVenues, table(request.tableQrToken()), errors);
    }

    /** Стоп-лист и расписание блюда; null — блюдо можно заказать. */
    private static String dishError(Dish dish, LocalTime at) {
        if (!dish.isAvailable()) {
            return "Блюдо закончилось";
        }
        if (!DishSchedule.isVisibleAt(dish.getAvailableFrom(), dish.getAvailableTo(), at)) {
            return "Блюдо в это время не подаётся";
        }
        return null;
    }

    /**
     * Выбранные варианты → модификаторы снимка в порядке меню (группа, вариант). Повтор, вариант на стопе, меньше
     * minSelect или больше maxSelect в группе, вариант другого блюда → текст ошибки; null — выбор верный.
     */
    static String pickModifiers(List<ModifierGroupResponse> groups, List<Long> optionIds, List<QuotedModifier> out) {
        Set<Long> chosen = new HashSet<>(optionIds);
        if (chosen.size() != optionIds.size()) {
            return "Вариант выбран дважды";
        }
        int matched = 0;
        for (ModifierGroupResponse group : groups) {
            int count = 0;
            for (ModifierOptionResponse option : group.options()) {
                if (!chosen.contains(option.id())) {
                    continue;
                }
                if (!option.available()) {
                    return "Вариант «" + option.name().ru() + "» закончился";
                }
                count++;
                out.add(new QuotedModifier(group.name(), option.name(), option.priceDelta()));
            }
            if (count < group.minSelect()) {
                return "Выберите в группе «" + group.name().ru() + "» не меньше " + group.minSelect();
            }
            if (count > group.maxSelect()) {
                return "В группе «" + group.name().ru() + "» можно выбрать не больше " + group.maxSelect();
            }
            matched += count;
        }
        return matched == chosen.size() ? null : "Вариант не относится к этому блюду";
    }

    /**
     * Работает ли точка в момент заказа.
     * shortcut: только «временно закрыто», без часов работы — часы и {@code isOpenAt} делает BK-08; после его
     * слияния заменить на {@code venueHoursService.isOpenAt(venueId, request.at())} (AT-09b).
     */
    private static boolean isOpen(Venue venue) {
        return !venue.isPaused();
    }

    /** Стол по токену QR: нет токена, нет стола или стол выключен → null (order сам пишет «Стол не найден»). */
    private QuotedTable table(String qrToken) {
        if (qrToken == null || qrToken.isBlank()) {
            return null;
        }
        return tableRepository.findByQrToken(qrToken)
                .filter(DiningTable::isActive)
                .flatMap(table -> hallRepository.findById(table.getHallId())
                        .map(hall -> new QuotedTable(table.getId(), table.getNumber(), hall.getId(), hall.getFloor())))
                .orElse(null);
    }

    private static Set<Long> ids(Stream<Long> ids) {
        return ids.filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private static <T> Map<Long, T> byId(List<T> rows, Function<T, Long> id) {
        return rows.stream().collect(Collectors.toMap(id, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }
}
