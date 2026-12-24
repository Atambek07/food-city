package kg.foodcity.core.modifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.venue.Venue;
import kg.foodcity.core.venue.VenueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Схема V6 на настоящем PostgreSQL: entity совпадают с таблицами (иначе контекст не поднимется — ddl-auto validate),
 * CHECK-ограничения ловят неверную структуру даже в обход сервиса, удаление блюда уносит группы и варианты.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ModifierSchemaTest {

    @Autowired
    ModifierGroupRepository groupRepository;

    @Autowired
    ModifierOptionRepository optionRepository;

    @Autowired
    DishRepository dishRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    AppUserRepository userRepository;

    Long dishId;

    @BeforeEach
    void setUp() {
        cleanUp();
        // сотрудники других тестов ссылаются на точки — убираем их, чтобы пересоздать точку
        userRepository.deleteAll();
        venueRepository.deleteAll();
        Venue venue = new Venue();
        venue.setSlug("kese");
        venue.setNameKg("KESE Чайкана");
        venue.setNameRu("KESE Чайкана");
        Long venueId = venueRepository.save(venue).getId();
        Category category = new Category();
        category.setVenueId(venueId);
        category.setNameKg("Чай");
        category.setNameRu("Чай");
        Long categoryId = categoryRepository.save(category).getId();
        Dish dish = new Dish();
        dish.setVenueId(venueId);
        dish.setCategoryId(categoryId);
        dish.setNameKg("Кара чай");
        dish.setNameRu("Чёрный чай");
        dish.setPrice(new BigDecimal("150.00"));
        dish.setPrepMinutes(5);
        dishId = dishRepository.save(dish).getId();
    }

    // БД общая для всех тестов: блюда и категории не оставляем, иначе чужие тесты не смогут удалить точки
    @AfterEach
    void cleanUp() {
        dishRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    @Test
    void groupAndOptionAreStoredWithMoneyAsNumeric() {
        ModifierGroup group = groupRepository.save(group(ModifierType.MULTI, 0, 3, false));
        ModifierOption option = optionRepository.save(option(group.getId(), "30.5"));

        ModifierOption loaded = optionRepository.findById(option.getId()).orElseThrow();
        assertThat(loaded.getPriceDelta()).isEqualByComparingTo("30.50");
        assertThat(loaded.isAvailable()).isTrue();
        assertThat(groupRepository.findAllByDishIdOrderBySortOrderAscIdAsc(dishId))
                .extracting(ModifierGroup::getId).containsExactly(group.getId());
    }

    @Test
    void deletingDishDeletesItsGroupsAndOptions() {
        ModifierGroup group = groupRepository.save(group(ModifierType.SINGLE, 1, 1, true));
        ModifierOption option = optionRepository.save(option(group.getId(), "0"));

        dishRepository.deleteById(dishId);

        assertThat(groupRepository.existsById(group.getId())).isFalse();
        assertThat(optionRepository.existsById(option.getId())).isFalse();
    }

    @Test
    void deletingGroupDeletesItsOptions() {
        ModifierGroup group = groupRepository.save(group(ModifierType.MULTI, 0, 2, false));
        ModifierOption option = optionRepository.save(option(group.getId(), "70"));

        groupRepository.deleteById(group.getId());

        assertThat(optionRepository.existsById(option.getId())).isFalse();
    }

    /** Сервис отвечает 400 раньше, но если кто-то запишет в обход него — неверную структуру не пропустит сама БД. */
    @Test
    void databaseRejectsWrongStructure() {
        assertRejected(group(ModifierType.SINGLE, 0, 2, false)); // SINGLE — только max 1
        assertRejected(group(ModifierType.MULTI, 3, 2, false)); // min > max
        assertRejected(group(ModifierType.MULTI, 0, 2, true)); // обязательная — min хотя бы 1
        assertRejected(group(ModifierType.MULTI, -1, 2, false)); // min < 0
        assertRejected(group(ModifierType.MULTI, 0, 0, false)); // max < 1

        ModifierGroup group = groupRepository.save(group(ModifierType.MULTI, 0, 2, false));
        assertThatThrownBy(() -> optionRepository.saveAndFlush(option(group.getId(), "-1")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void assertRejected(ModifierGroup group) {
        assertThatThrownBy(() -> groupRepository.saveAndFlush(group))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private ModifierGroup group(ModifierType type, int min, int max, boolean required) {
        ModifierGroup group = new ModifierGroup();
        group.setDishId(dishId);
        group.setNameKg("Кошумчалар");
        group.setNameRu("Добавки к чаю");
        group.setType(type);
        group.setMinSelect(min);
        group.setMaxSelect(max);
        group.setRequired(required);
        return group;
    }

    private ModifierOption option(Long groupId, String priceDelta) {
        ModifierOption option = new ModifierOption();
        option.setGroupId(groupId);
        option.setNameKg("Жалбыз");
        option.setNameRu("Мята");
        option.setPriceDelta(new BigDecimal(priceDelta));
        return option;
    }
}
