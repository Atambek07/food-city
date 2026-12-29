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
import kg.foodcity.core.combo.ComboRepository;
import kg.foodcity.core.combo.dto.ComboResponse;
import kg.foodcity.core.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.core.common.i18n.ErrorTexts;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.dish.DishSchedule;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.modifier.ModifierLoader;
import kg.foodcity.core.modifier.dto.ModifierGroupResponse;
import kg.foodcity.core.modifier.dto.ModifierOptionResponse;
import kg.foodcity.core.quote.dto.InternalQuoteRequest.CartItem;
import kg.foodcity.core.quote.dto.InternalQuoteRequest.ComboItem;
import kg.foodcity.core.quote.dto.InternalQuoteRequest;
import kg.foodcity.core.quote.dto.InternalQuoteResponse.QuotedCombo;
import kg.foodcity.core.quote.dto.InternalQuoteResponse.QuotedItem;
import kg.foodcity.core.quote.dto.InternalQuoteResponse.QuotedModifier;
import kg.foodcity.core.quote.dto.InternalQuoteResponse.QuotedTable;
import kg.foodcity.core.quote.dto.InternalQuoteResponse.QuotedVenue;
import kg.foodcity.core.quote.dto.InternalQuoteResponse;
import kg.foodcity.core.setting.SettingKey;
import kg.foodcity.core.setting.SettingService;
import kg.foodcity.core.table.DiningTable;
import kg.foodcity.core.table.DiningTableRepository;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueHoursService;
import kg.foodcity.core.venue.VenueRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Расчёт корзины для order-service (ТЗ §6.3, §8; AT-04b): цены из БД, модификаторы по правилам группы, стоп-лист
 * блюда и варианта, расписание блюда в момент {@code at} (Бишкек), часы работы и «временно закрыто» точки в момент
 * {@code at} (BK-08, AT-09b: у предзаказа — время предзаказа) и стол из QR.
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
    private final ComboRepository comboRepository;
    private final VenueHoursService venueHoursService;
    private final Clock clock;
    private final SettingService settings;

    public QuoteService(DishRepository dishRepository, CategoryRepository categoryRepository,
            VenueRepository venueRepository, ModifierLoader modifierLoader, DiningTableRepository tableRepository,
            HallRepository hallRepository, ComboRepository comboRepository, VenueHoursService venueHoursService,
            Clock clock, SettingService settings) {
        this.settings = settings;
        this.dishRepository = dishRepository;
        this.categoryRepository = categoryRepository;
        this.venueRepository = venueRepository;
        this.modifierLoader = modifierLoader;
        this.tableRepository = tableRepository;
        this.hallRepository = hallRepository;
        this.comboRepository = comboRepository;
        this.venueHoursService = venueHoursService;
        this.clock = clock;
    }

    /** Название в причине ошибки — на языке гостя (order пересылает его Accept-Language), текст переведёт контроллер. */
    static String inLang(LocalizedText name) {
        return ErrorTexts.requestIsKg() && name.kg() != null && !name.kg().isBlank() ? name.kg() : name.ru();
    }

    public InternalQuoteResponse quote(InternalQuoteRequest request) {
        List<CartItem> cart = request.items();
        Map<Long, Dish> dishes = byId(dishRepository.findAllById(ids(cart.stream().flatMap(item -> Stream.concat(
                Stream.of(item.dishId()), item.comboItems().stream().map(ComboItem::dishId))))), Dish::getId);
        Map<Long, Category> categories = byId(categoryRepository.findAllById(
                ids(dishes.values().stream().map(Dish::getCategoryId))), Category::getId);
        Map<Long, Venue> venues = byId(venueRepository.findAllById(
                ids(dishes.values().stream().map(Dish::getVenueId))), Venue::getId);
        Map<Long, List<ModifierGroupResponse>> groups = modifierLoader.forDishes(dishes.keySet());
        Map<Long, ComboResponse> combos = byId(comboRepository.findAllById(ids(cart.stream().map(CartItem::comboId))),
                ComboResponse::id);
        // расписание — по времени суток Бишкека в момент at (у предзаказа это его время, а не «сейчас»)
        LocalTime at = request.at().atZoneSameInstant(clock.getZone()).toLocalTime();
        Context context = new Context(dishes, categories, groups, at);

        List<QuotedItem> items = new ArrayList<>();
        List<FieldError> errors = new ArrayList<>();
        for (int i = 0; i < cart.size(); i++) {
            CartItem item = cart.get(i);
            List<QuotedItem> quoted = new ArrayList<>();
            String error = item.comboId() == null
                    ? context.quoteDish(i, item.dishId(), item.optionIds(), null, null, quoted)
                    : context.quoteCombo(i, combos.get(item.comboId()), item.comboItems(), quoted);
            if (error != null) {
                errors.add(new FieldError("items[" + i + "]", error));
            } else {
                items.addAll(quoted);
            }
        }
        QuotedTable table = table(request.tableQrToken());
        items = drinksToFloorVenue(items, venues, table);
        List<QuotedVenue> quotedVenues = venues.values().stream()
                .map(venue -> new QuotedVenue(venue.getId(), new LocalizedText(venue.getNameKg(), venue.getNameRu()),
                        venueHoursService.isOpenAt(venue.getId(), request.at())))
                .toList();
        return new InternalQuoteResponse(items, quotedVenues, table, errors);
    }

    /**
     * Бар относится к точке своего этажа (владелец 27.12, настройки V55): позиции меню напитков переходят к KESE
     * (этажи 1–2, без стола — «с собой», доставка, предзаказ) или к Tez Tez (этаж 3), готовит их бармен этой точки
     * (цех бара этажа ставит order-service). Точки нет в базе или в настройке — позиции остаются как были.
     */
    private List<QuotedItem> drinksToFloorVenue(List<QuotedItem> items, Map<Long, Venue> venues, QuotedTable table) {
        Venue drinks = venues.values().stream()
                .filter(v -> v.getSlug().equals(settings.getString(SettingKey.BAR_DRINKS_VENUE))).findFirst().orElse(null);
        if (drinks == null) {
            return items;
        }
        String targetSlug = table == null ? settings.getString(SettingKey.BAR_DEFAULT_VENUE)
                : floorVenues().getOrDefault(table.floor(), settings.getString(SettingKey.BAR_DEFAULT_VENUE));
        Venue target = venueRepository.findBySlug(targetSlug).orElse(null);
        if (target == null || target.getId().equals(drinks.getId())) {
            return items;
        }
        venues.remove(drinks.getId());
        venues.putIfAbsent(target.getId(), target);
        return items.stream().map(i -> !i.venueId().equals(drinks.getId()) ? i
                : new QuotedItem(i.index(), i.dishId(), target.getId(), i.name(), i.station(), i.unitPrice(),
                        i.prepMinutes(), i.modifiers(), i.combo())).toList();
    }

    /** {@code "1:kese,2:kese,3:tez-tez"} → этаж → slug; испорченная пара пропускается. */
    private Map<Integer, String> floorVenues() {
        Map<Integer, String> map = new java.util.HashMap<>();
        for (String pair : settings.getString(SettingKey.BAR_VENUE_BY_FLOOR).split(",")) {
            String[] kv = pair.strip().split(":");
            if (kv.length == 2 && kv[0].strip().matches("\\d+")) {
                map.put(Integer.valueOf(kv[0].strip()), kv[1].strip());
            }
        }
        return map;
    }

    /** Данные корзины, прочитанные пачкой, и расчёт одной позиции по ним. */
    private record Context(Map<Long, Dish> dishes, Map<Long, Category> categories,
            Map<Long, List<ModifierGroupResponse>> groups, LocalTime at) {

        /**
         * Блюдо → позиция снимка в {@code out}. {@code basePrice} — цена позиции без доплат (null — цена блюда; у блюд
         * комбо — цена комбо у первого и 0 у остальных). Ошибка → текст, в {@code out} ничего не добавлено.
         */
        String quoteDish(int index, Long dishId, List<Long> optionIds, BigDecimal basePrice, QuotedCombo combo,
                List<QuotedItem> out) {
            Dish dish = dishes.get(dishId);
            String error = dish == null ? "Блюдо не найдено" : dishError(dish, at);
            List<QuotedModifier> modifiers = new ArrayList<>();
            if (error == null) {
                error = pickModifiers(groups.getOrDefault(dish.getId(), List.of()), optionIds, modifiers);
            }
            if (error != null) {
                return combo == null ? error : "«" + (dish == null ? dishId : dish.getNameRu()) + "»: " + error;
            }
            BigDecimal unitPrice = modifiers.stream().map(QuotedModifier::priceDelta)
                    .reduce(basePrice != null ? basePrice : dish.getPrice(), BigDecimal::add);
            out.add(new QuotedItem(index, dish.getId(), dish.getVenueId(),
                    new LocalizedText(dish.getNameKg(), dish.getNameRu()),
                    categories.get(dish.getCategoryId()).getStation(), unitPrice, dish.getPrepMinutes(), modifiers,
                    combo));
            return null;
        }

        /**
         * Комбо (AT-14a): окно комбо в момент at, по одному блюду на слот (в порядке слотов), блюдо из своего слота,
         * каждое блюдо — как обычная позиция (стоп, расписание, варианты). Цена комбо — у первой позиции, доплаты за
         * варианты — у своих блюд (решение AT-14a в decisions.md).
         */
        String quoteCombo(int index, ComboResponse combo, List<ComboItem> chosen, List<QuotedItem> out) {
            if (combo == null) {
                return "Комбо не найдено";
            }
            if (!DishSchedule.isVisibleAt(combo.activeFrom(), combo.activeTo(), at)) {
                return "Комбо в это время недоступно";
            }
            if (chosen.size() != combo.slots().size()) {
                return "Выберите по одному блюду в каждом слоте комбо";
            }
            QuotedCombo label = new QuotedCombo(combo.id(), combo.name());
            List<QuotedItem> parts = new ArrayList<>();
            for (int j = 0; j < chosen.size(); j++) {
                ComboResponse.Slot slot = combo.slots().get(j);
                ComboItem item = chosen.get(j);
                if (!slot.dishIds().contains(item.dishId())) {
                    return "Блюдо не входит в слот «" + inLang(slot.name()) + "»";
                }
                String error = quoteDish(index, item.dishId(), item.optionIds(),
                        j == 0 ? combo.price() : BigDecimal.ZERO.setScale(2), label, parts);
                if (error != null) {
                    return error;
                }
            }
            out.addAll(parts);
            return null;
        }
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
                    return "Вариант «" + inLang(option.name()) + "» закончился";
                }
                count++;
                out.add(new QuotedModifier(group.name(), option.name(), option.priceDelta()));
            }
            if (count < group.minSelect()) {
                return "Выберите в группе «" + inLang(group.name()) + "» не меньше " + group.minSelect();
            }
            if (count > group.maxSelect()) {
                return "В группе «" + inLang(group.name()) + "» можно выбрать не больше " + group.maxSelect();
            }
            matched += count;
        }
        return matched == chosen.size() ? null : "Вариант не относится к этому блюду";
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
