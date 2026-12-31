package kg.foodcity.core.seed;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import kg.foodcity.core.TestAppProperties;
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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Загрузчик демо-меню без Spring: файлы во временной папке, репозитории — заглушки Mockito. */
class MenuSeedLoaderTest {

    private static final ValidatorFactory factory = Validation.buildDefaultValidatorFactory();

    @TempDir
    Path seedDir;

    private final VenueRepository venueRepository = mock(VenueRepository.class);
    private final VenueHoursRepository hoursRepository = mock(VenueHoursRepository.class);
    private final CategoryRepository categoryRepository = mock(CategoryRepository.class);
    private final DishRepository dishRepository = mock(DishRepository.class);
    private final ModifierGroupRepository groupRepository = mock(ModifierGroupRepository.class);
    private final ModifierOptionRepository optionRepository = mock(ModifierOptionRepository.class);

    private final List<Venue> venues = new ArrayList<>();
    private final List<VenueHours> hours = new ArrayList<>();
    private final List<Category> categories = new ArrayList<>();
    private final List<Dish> dishes = new ArrayList<>();
    private final List<ModifierGroup> groups = new ArrayList<>();
    private final List<ModifierOption> options = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong(100);

    @AfterAll
    static void closeFactory() {
        factory.close();
    }

    @BeforeEach
    void rememberSaves() {
        when(venueRepository.save(any())).thenAnswer(call -> saved(venues, call.getArgument(0)));
        when(categoryRepository.save(any())).thenAnswer(call -> saved(categories, call.getArgument(0)));
        when(dishRepository.save(any())).thenAnswer(call -> saved(dishes, call.getArgument(0)));
        when(groupRepository.save(any())).thenAnswer(call -> saved(groups, call.getArgument(0)));
        when(optionRepository.saveAll(anyList())).thenAnswer(call -> {
            List<ModifierOption> group = call.getArgument(0);
            options.addAll(group);
            return group;
        });
        when(hoursRepository.saveAll(anyList())).thenAnswer(call -> {
            List<VenueHours> week = call.getArgument(0);
            hours.addAll(week);
            return week;
        });
    }

    /** Как IDENTITY в БД: при сохранении сущность получает следующий id. */
    private <T> T saved(List<T> list, T entity) {
        ReflectionTestUtils.setField(entity, "id", ids.incrementAndGet());
        list.add(entity);
        return entity;
    }

    private MenuSeedLoader loader() {
        return loader(seedDir.toString());
    }

    private MenuSeedLoader loader(String dir) {
        return new MenuSeedLoader(new ObjectMapper(), factory.getValidator(), venueRepository, hoursRepository,
                categoryRepository, dishRepository, groupRepository, optionRepository, mock(DishPhotoSeeder.class),
                TestAppProperties.withSeedDir(dir));
    }

    private void file(String name, String json) throws IOException {
        Files.createDirectories(seedDir.resolve("menu"));
        Files.writeString(seedDir.resolve("menu").resolve(name), json);
    }

    private static String venue(String slug, int sortOrder) {
        return """
                {
                  "slug": "%s",
                  "name": { "kg": "%s kg", "ru": "%s ru" },
                  "sortOrder": %d,
                  "hours": [
                    { "dayOfWeek": 1, "openTime": "00:00", "closeTime": "24:00" },
                    { "dayOfWeek": 2, "openTime": "10:00", "closeTime": "24:00" }
                  ],
                  "categories": [
                    {
                      "name": { "kg": "САЛАТТАР", "ru": "Салаты" },
                      "station": "COLD",
                      "dishes": [
                        { "name": { "kg": "Оливье", "ru": "Оливье" }, "price": 270, "weight": "300 г", "prepMinutes": 10 },
                        { "name": { "kg": "Шакарап", "ru": "Шакарап" }, "price": 230.50, "weight": null, "prepMinutes": 10 }
                      ]
                    },
                    {
                      "name": { "kg": "ЧАЙЛАР", "ru": "Чаи" },
                      "station": null,
                      "dishes": [
                        { "name": { "kg": "Кара чай", "ru": "Чай черный" }, "price": 110, "weight": "900 мл", "prepMinutes": 5 }
                      ]
                    }
                  ]
                }
                """.formatted(slug, slug, slug, sortOrder);
    }

    @Test
    void savesVenueHoursCategoriesAndDishesInFileOrder() throws IOException {
        file("kese.json", venue("kese", 1));

        loader().run(null);

        assertThat(venues).singleElement().satisfies(venue -> {
            assertThat(venue.getSlug()).isEqualTo("kese");
            assertThat(venue.getNameKg()).isEqualTo("kese kg");
            assertThat(venue.getNameRu()).isEqualTo("kese ru");
            assertThat(venue.getSortOrder()).isEqualTo(1);
            assertThat(venue.isPaused()).isFalse();
            assertThat(venue.getDescriptionRu()).isNull();
            assertThat(venue.getLogoUrl()).isNull();
        });
        Long venueId = venues.get(0).getId();
        assertThat(hours).extracting(VenueHours::getVenueId, VenueHours::getDayOfWeek, VenueHours::getOpenTime,
                        VenueHours::getCloseTime)
                .containsExactly(tuple(venueId, (short) 1, "00:00", "24:00"),
                        tuple(venueId, (short) 2, "10:00", "24:00"));
        assertThat(categories).extracting(Category::getNameRu, Category::getStation, Category::getSortOrder)
                .containsExactly(tuple("Салаты", Station.COLD, 0),
                        tuple("Чаи", null, 1));
        assertThat(categories).allSatisfy(category -> assertThat(category.getVenueId()).isEqualTo(venueId));

        Long salads = categories.get(0).getId();
        Long teas = categories.get(1).getId();
        assertThat(dishes).extracting(Dish::getNameRu, Dish::getCategoryId, Dish::getPrice, Dish::getWeight,
                        Dish::getPrepMinutes)
                .containsExactly(
                        tuple("Оливье", salads, new BigDecimal("270"), "300 г", 10),
                        tuple("Шакарап", salads, new BigDecimal("230.50"), null, 10),
                        tuple("Чай черный", teas, new BigDecimal("110"), "900 мл", 5));
        assertThat(dishes).allSatisfy(dish -> {
            assertThat(dish.getVenueId()).isEqualTo(venueId);
            assertThat(dish.getNameKg()).isNotBlank();
            assertThat(dish.isAvailable()).isTrue();
            assertThat(dish.getTags()).isEmpty();
            assertThat(dish.getAvailableFrom()).isNull();
        });
        // поля modifierGroups в файле нет — у блюд нет модификаторов
        verify(groupRepository, never()).save(any());
    }

    private static String venueWithBoorsok(String modifierGroups) {
        return """
                {
                  "slug": "kese", "name": { "kg": "KESE", "ru": "KESE" }, "sortOrder": 1, "hours": [],
                  "categories": [
                    {
                      "name": { "kg": "НАН АЗЫКТАРЫ", "ru": "Хлебные изделия" }, "station": "BAKERY",
                      "dishes": [
                        { "name": { "kg": "Боорсок", "ru": "Боорсоки" }, "price": 110, "weight": "200 г / 1 кг",
                          "prepMinutes": 10, "modifierGroups": %s },
                        { "name": { "kg": "Токоч", "ru": "Лепешка" }, "price": 65, "weight": "185 г",
                          "prepMinutes": 10, "modifierGroups": [] }
                      ]
                    }
                  ]
                }
                """.formatted(modifierGroups);
    }

    @Test
    void savesModifierGroupsAndOptionsInFileOrder() throws IOException {
        file("kese.json", venueWithBoorsok("""
                [
                  { "name": { "kg": "Өлчөм", "ru": "Размер" }, "type": "SINGLE",
                    "minSelect": 1, "maxSelect": 1, "required": true,
                    "options": [ { "name": { "kg": "200 г", "ru": "200 г" }, "priceDelta": 0 },
                                 { "name": { "kg": "1 кг", "ru": "1 кг" }, "priceDelta": 340 } ] },
                  { "name": { "kg": "Соустар", "ru": "Соусы" }, "type": "MULTI",
                    "minSelect": 0, "maxSelect": 2, "required": false,
                    "options": [ { "name": { "kg": "Сыр менен", "ru": "Сырный" }, "priceDelta": 50 },
                                 { "name": { "kg": "Барбекю", "ru": "Барбекю" }, "priceDelta": 60.50 } ] }
                ]"""));

        loader().run(null);

        Long boorsok = dishes.get(0).getId();
        assertThat(groups).extracting(ModifierGroup::getDishId, ModifierGroup::getNameKg, ModifierGroup::getNameRu,
                        ModifierGroup::getType, ModifierGroup::getMinSelect, ModifierGroup::getMaxSelect,
                        ModifierGroup::isRequired, ModifierGroup::getSortOrder)
                .containsExactly(tuple(boorsok, "Өлчөм", "Размер", ModifierType.SINGLE, 1, 1, true, 0),
                        tuple(boorsok, "Соустар", "Соусы", ModifierType.MULTI, 0, 2, false, 1));
        Long size = groups.get(0).getId();
        Long sauces = groups.get(1).getId();
        assertThat(options).extracting(ModifierOption::getGroupId, ModifierOption::getNameKg,
                        ModifierOption::getNameRu, ModifierOption::getPriceDelta, ModifierOption::getSortOrder,
                        ModifierOption::isAvailable)
                .containsExactly(tuple(size, "200 г", "200 г", new BigDecimal("0"), 0, true),
                        tuple(size, "1 кг", "1 кг", new BigDecimal("340"), 1, true),
                        tuple(sauces, "Сыр менен", "Сырный", new BigDecimal("50"), 0, true),
                        tuple(sauces, "Барбекю", "Барбекю", new BigDecimal("60.50"), 1, true));
    }

    @Test
    void brokenGroupRulesAreRejectedLikeInManagerForm() throws IOException {
        file("kese.json", venueWithBoorsok("""
                [
                  { "name": { "kg": "a", "ru": "a" }, "type": "SINGLE", "minSelect": 1, "maxSelect": 2, "required": true,
                    "options": [ { "name": { "kg": "x", "ru": "x" }, "priceDelta": -5 } ] },
                  { "name": { "kg": "b", "ru": "b" }, "type": "MULTI", "minSelect": 3, "maxSelect": 2, "required": false,
                    "options": [] },
                  { "name": { "kg": "c", "ru": "c" }, "type": "MULTI", "minSelect": 0, "maxSelect": 2, "required": true,
                    "options": [ { "name": { "kg": "y", "ru": "" }, "priceDelta": 0 } ] }
                ]"""));

        assertThatThrownBy(() -> loader().run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("modifierGroups[0].singleChoosesOne — В группе SINGLE гость выбирает один вариант")
                .hasMessageContaining("modifierGroups[0].options[0].priceDelta — Доплата не может быть отрицательной")
                .hasMessageContaining("modifierGroups[1].minNotAboveMax — minSelect не может быть больше maxSelect")
                .hasMessageContaining("modifierGroups[1].options — В группе нет вариантов")
                .hasMessageContaining("modifierGroups[2].requiredChoosesSomething — Обязательная группа")
                .hasMessageContaining("modifierGroups[2].options[0].name.ru — Заполните текст на русском");
        verify(venueRepository, never()).save(any());
        verify(groupRepository, never()).save(any());
    }

    @Test
    void venuesAreSavedBySortOrderNotByFileName() throws IOException {
        file("a.json", venue("drinks", 3));
        file("b.json", venue("tez-tez", 2));
        file("c.json", venue("kese", 1));
        file("notes.txt", "не JSON — не читаем");

        loader().run(null);

        assertThat(venues).extracting(Venue::getSlug).containsExactly("kese", "tez-tez", "drinks");
    }

    @Test
    void venueWhoseSlugExistsIsSkippedWhole() throws IOException {
        file("kese.json", venue("kese", 1));
        file("drinks.json", venue("drinks", 3));
        when(venueRepository.existsBySlug("kese")).thenReturn(true);

        loader().run(null);

        assertThat(venues).extracting(Venue::getSlug).containsExactly("drinks");
        assertThat(categories).hasSize(2).allSatisfy(c -> assertThat(c.getVenueId()).isEqualTo(venues.get(0).getId()));
        assertThat(dishes).hasSize(3);
    }

    @Test
    void missingFolderOrNoJsonFilesStopsStartup() throws IOException {
        assertThatThrownBy(() -> loader(seedDir.resolve("nope").toString()).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("нет папки")
                .hasMessageContaining("app.seed.dir");

        file("readme.txt", "пусто");
        assertThatThrownBy(() -> loader().run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("нет файлов *.json");
        verify(venueRepository, never()).save(any());
    }

    @Test
    void errorInAnyFileStopsBeforeFirstWriteAndNamesEveryField() throws IOException {
        file("a.json", venue("kese", 1));
        file("b.json", venue("tez-tez", 2)
                .replace("\"kg\": \"Оливье\"", "\"kg\": \" \"")
                .replace("\"price\": 270", "\"price\": -1")
                .replace("\"prepMinutes\": 5", "\"prepMinutes\": 0")
                .replace("\"dayOfWeek\": 2", "\"dayOfWeek\": 1"));

        assertThatThrownBy(() -> loader().run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ошибки в b.json")
                .hasMessageContaining("categories[0].dishes[0].name.kg — Заполните текст на кыргызском")
                .hasMessageContaining("categories[0].dishes[0].price — Цена не может быть отрицательной")
                .hasMessageContaining("categories[1].dishes[0].prepMinutes — Время готовки — от 1 минуты")
                .hasMessageContaining("Этот день недели уже есть в расписании");
        // a.json правильный, но и его нет в базе: сначала проверка всех файлов, потом запись
        verify(venueRepository, never()).save(any());
        verify(dishRepository, never()).save(any());
    }

    @Test
    void emptyVenueOrBadSlugIsRejected() throws IOException {
        file("bad.json", """
                { "slug": "KESE!", "name": { "kg": "a", "ru": "b" }, "sortOrder": -1, "hours": [], "categories": [] }
                """);

        assertThatThrownBy(() -> loader().run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("slug — 2–50 символов")
                .hasMessageContaining("sortOrder — Порядок не может быть отрицательным")
                .hasMessageContaining("categories — У точки нет категорий");
    }

    @Test
    void typoInFieldNameOrBrokenJsonStopsStartup() throws IOException {
        file("kese.json", venue("kese", 1).replace("\"prepMinutes\": 10", "\"prepMinute\": 10"));
        assertThatThrownBy(() -> loader().run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("не читается kese.json")
                .hasMessageContaining("prepMinute");

        file("kese.json", "{ \"slug\": ");
        assertThatThrownBy(() -> loader().run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("не читается kese.json");

        file("kese.json", venue("kese", 1).replace("\"COLD\"", "\"BAR_1\""));
        assertThatThrownBy(() -> loader().run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BAR_1");

        file("kese.json", venueWithBoorsok("""
                [ { "name": { "kg": "a", "ru": "a" }, "type": "ONE", "minSelect": 1, "maxSelect": 1, "required": true,
                    "options": [ { "name": { "kg": "x", "ru": "x" }, "priceDelta": 0 } ] } ]"""));
        assertThatThrownBy(() -> loader().run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ONE");
        verify(venueRepository, never()).save(any());
    }

    @Test
    void sameSlugInTwoFilesStopsStartup() throws IOException {
        file("kese.json", venue("kese", 1));
        file("kese-copy.json", venue("kese", 2));

        assertThatThrownBy(() -> loader().run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("slug kese повторяется")
                .hasMessageContaining("kese.json");
        verify(venueRepository, never()).save(any());
    }
}
