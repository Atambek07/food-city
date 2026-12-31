package kg.foodcity.core.seed;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.common.config.AppProperties;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.modifier.ModifierGroup;
import kg.foodcity.core.modifier.ModifierGroupRepository;
import kg.foodcity.core.modifier.ModifierOption;
import kg.foodcity.core.modifier.ModifierOptionRepository;
import kg.foodcity.core.seed.dto.SeedCategory;
import kg.foodcity.core.seed.dto.SeedDish;
import kg.foodcity.core.seed.dto.SeedModifierGroup;
import kg.foodcity.core.seed.dto.SeedOption;
import kg.foodcity.core.seed.dto.SeedVenue;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueHours;
import kg.foodcity.core.venue.VenueHoursRepository;
import kg.foodcity.core.venue.VenueRepository;
import kg.foodcity.core.venue.dto.VenueHoursRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Демо-меню Food City при старте (BK-10): точки, часы работы, категории, блюда и их модификаторы
 * из {@code <app.seed.dir>/menu/*.json}.
 * Файлы собирает {@code seed/tools/BuildMenu.java} из таблицы Бегимай. Включается только профилем {@code demo-seed}
 * (в Docker его задаёт compose.yaml), по образцу {@code training-bank} у order.
 * <ul>
 *   <li>Сначала читает и проверяет все файлы, потом пишет — одной транзакцией: ошибка в любом файле, и в базе
 *       не появится ничего.</li>
 *   <li>Точку, чей slug уже есть в базе, пропускает целиком: повторный старт ничего не дублирует и не трогает
 *       правки менеджера.</li>
 *   <li>Пишет прямо в репозитории, как {@link kg.foodcity.core.auth.AdminBootstrap}: сервисы меню берут точку
 *       из токена менеджера, а при старте токена нет. Те же проверки, что в формах, стоят на DTO из {@code seed.dto}.</li>
 * </ul>
 */
@Component
@Profile("demo-seed")
public class MenuSeedLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MenuSeedLoader.class);

    private final ObjectReader reader;
    private final Validator validator;
    private final VenueRepository venueRepository;
    private final VenueHoursRepository hoursRepository;
    private final CategoryRepository categoryRepository;
    private final DishRepository dishRepository;
    private final ModifierGroupRepository groupRepository;
    private final ModifierOptionRepository optionRepository;
    private final Path menuDir;
    private final DishPhotoSeeder photoSeeder;

    public MenuSeedLoader(ObjectMapper objectMapper, Validator validator, VenueRepository venueRepository,
            VenueHoursRepository hoursRepository, CategoryRepository categoryRepository, DishRepository dishRepository,
            ModifierGroupRepository groupRepository, ModifierOptionRepository optionRepository,
            DishPhotoSeeder photoSeeder, AppProperties app) {
        String seedDir = app.seed().dir();
        // опечатка в имени поля («prepMinute») — ошибка, а не молча пропущенное поле
        this.reader = objectMapper.readerFor(SeedVenue.class).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        this.validator = validator;
        this.venueRepository = venueRepository;
        this.hoursRepository = hoursRepository;
        this.categoryRepository = categoryRepository;
        this.dishRepository = dishRepository;
        this.groupRepository = groupRepository;
        this.optionRepository = optionRepository;
        this.menuDir = Path.of(seedDir, "menu");
        this.photoSeeder = photoSeeder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (SeedVenue venue : readAll()) {
            if (venueRepository.existsBySlug(venue.slug())) {
                log.info("Демо-меню: точка {} уже есть в базе — пропускаю целиком", venue.slug());
                continue;
            }
            save(venue);
        }
        // после меню: на только что созданной базе блюд до этого ещё нет
        photoSeeder.attach();
    }

    /** Все файлы папки — до первой записи в базу; точки — по sortOrder, как в списке точек у гостя. */
    private List<SeedVenue> readAll() {
        if (!Files.isDirectory(menuDir)) {
            throw new IllegalStateException(
                    "Демо-меню: нет папки " + menuDir.toAbsolutePath() + " (настройка app.seed.dir)");
        }
        List<Path> files;
        try (Stream<Path> list = Files.list(menuDir)) {
            files = list.filter(file -> file.getFileName().toString().endsWith(".json")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Демо-меню: не читается папка " + menuDir.toAbsolutePath(), e);
        }
        if (files.isEmpty()) {
            throw new IllegalStateException("Демо-меню: в папке " + menuDir.toAbsolutePath() + " нет файлов *.json");
        }
        List<SeedVenue> venues = new ArrayList<>();
        Set<String> slugs = new HashSet<>();
        for (Path file : files) {
            SeedVenue venue = read(file);
            if (!slugs.add(venue.slug())) {
                throw new IllegalStateException(
                        "Демо-меню: slug " + venue.slug() + " повторяется, второй раз — в " + file.getFileName());
            }
            venues.add(venue);
        }
        venues.sort(Comparator.comparingInt(SeedVenue::sortOrder).thenComparing(SeedVenue::slug));
        return venues;
    }

    private SeedVenue read(Path file) {
        SeedVenue venue;
        try {
            venue = reader.readValue(file.toFile());
        } catch (IOException e) {
            throw new IllegalStateException("Демо-меню: не читается " + file.getFileName() + ": " + e.getMessage(), e);
        }
        Set<ConstraintViolation<SeedVenue>> violations = validator.validate(venue);
        if (!violations.isEmpty()) {
            String errors = violations.stream()
                    .map(violation -> violation.getPropertyPath() + " — " + violation.getMessage())
                    .sorted()
                    .collect(Collectors.joining("; "));
            throw new IllegalStateException("Демо-меню: ошибки в " + file.getFileName() + ": " + errors);
        }
        return venue;
    }

    private void save(SeedVenue seed) {
        Venue venue = new Venue();
        venue.setSlug(seed.slug());
        venue.setNameKg(seed.name().kg());
        venue.setNameRu(seed.name().ru());
        venue.setSortOrder(seed.sortOrder());
        Long venueId = venueRepository.save(venue).getId();
        hoursRepository.saveAll(seed.hours().stream().map(day -> hours(venueId, day)).toList());

        int dishCount = 0;
        int groupCount = 0;
        for (int i = 0; i < seed.categories().size(); i++) {
            SeedCategory seedCategory = seed.categories().get(i);
            Category category = new Category();
            category.setVenueId(venueId);
            category.setNameKg(seedCategory.name().kg());
            category.setNameRu(seedCategory.name().ru());
            category.setStation(seedCategory.station());
            // порядок категорий в меню — как в файле
            category.setSortOrder(i);
            Long categoryId = categoryRepository.save(category).getId();
            for (SeedDish seedDish : seedCategory.dishes()) {
                // своего порядка у блюда нет: меню идёт по id, а id растут в порядке файла
                Long dishId = dishRepository.save(dish(venueId, categoryId, seedDish)).getId();
                dishCount++;
                groupCount += saveGroups(dishId, seedDish.modifierGroups());
            }
        }
        log.info("Демо-меню: загружена точка {} — {} категорий, {} блюд, {} групп модификаторов", seed.slug(),
                seed.categories().size(), dishCount, groupCount);
    }

    /** Группы блюда и их варианты, порядок — как в файле. Возвращает, сколько групп сохранено. */
    private int saveGroups(Long dishId, List<SeedModifierGroup> groups) {
        for (int i = 0; i < groups.size(); i++) {
            SeedModifierGroup seed = groups.get(i);
            ModifierGroup group = new ModifierGroup();
            group.setDishId(dishId);
            group.setNameKg(seed.name().kg());
            group.setNameRu(seed.name().ru());
            group.setType(seed.type());
            group.setMinSelect(seed.minSelect());
            group.setMaxSelect(seed.maxSelect());
            group.setRequired(seed.required());
            group.setSortOrder(i);
            Long groupId = groupRepository.save(group).getId();

            List<ModifierOption> options = new ArrayList<>();
            for (int j = 0; j < seed.options().size(); j++) {
                SeedOption seedOption = seed.options().get(j);
                ModifierOption option = new ModifierOption();
                option.setGroupId(groupId);
                option.setNameKg(seedOption.name().kg());
                option.setNameRu(seedOption.name().ru());
                option.setPriceDelta(seedOption.priceDelta());
                option.setSortOrder(j);
                options.add(option);
            }
            optionRepository.saveAll(options);
        }
        return groups.size();
    }

    private static VenueHours hours(Long venueId, VenueHoursRequest day) {
        VenueHours hours = new VenueHours();
        hours.setVenueId(venueId);
        hours.setDayOfWeek(day.dayOfWeek().shortValue());
        hours.setOpenTime(day.openTime());
        hours.setCloseTime(day.closeTime());
        return hours;
    }

    private static Dish dish(Long venueId, Long categoryId, SeedDish seed) {
        Dish dish = new Dish();
        dish.setVenueId(venueId);
        dish.setCategoryId(categoryId);
        dish.setNameKg(seed.name().kg());
        dish.setNameRu(seed.name().ru());
        dish.setPrice(seed.price());
        dish.setWeight(seed.weight());
        dish.setPrepMinutes(seed.prepMinutes());
        return dish;
    }
}
