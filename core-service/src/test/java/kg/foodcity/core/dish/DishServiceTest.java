package kg.foodcity.core.dish;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kg.foodcity.core.audit.AuditService;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.ForbiddenException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.common.security.OwnershipGuard;
import kg.foodcity.core.dish.dto.DishRequest;
import kg.foodcity.core.dish.dto.DishResponse;
import kg.foodcity.core.file.FileStorage;
import kg.foodcity.core.file.ImageSaved;
import kg.foodcity.core.menu.MenuCache;
import kg.foodcity.core.modifier.ModifierLoader;
import kg.foodcity.core.modifier.ModifierType;
import kg.foodcity.core.modifier.dto.ModifierGroupResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit-тест сервиса блюд: репозитории — mock-и, проверка владения — настоящая, «вошёл» менеджер точки {@value #OWN}.
 * Категория 10 — своей точки, категория 20 — чужой.
 */
@ExtendWith(MockitoExtension.class)
class DishServiceTest {

    static final long OWN = 1L;
    static final long FOREIGN = 2L;

    @Mock
    DishRepository dishRepository;

    @Mock
    CategoryRepository categoryRepository;

    @Mock
    FileStorage fileStorage;

    // mock без настройки отдаёт пустой список и пустую карту — у блюд этого теста модификаторов нет
    @Mock
    ModifierLoader modifierLoader;

    @Mock
    MenuCache menuCache;

    // журнал действий проверяет DishApiTest на настоящей БД; здесь — только вызов
    @Mock
    AuditService audit;

    @Spy
    OwnershipGuard ownershipGuard = new OwnershipGuard();

    @Mock
    ApplicationEventPublisher events;

    @InjectMocks
    DishService dishService;

    @BeforeEach
    void loginAsManagerOfOwnVenue() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "HS256")
                .claim("role", "VENUE_MANAGER").claim("venueId", OWN).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void findAllReadsOnlyOwnVenueWithOrWithoutCategory() {
        when(dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(OWN)).thenReturn(List.of(dish(100L, OWN, 0L)));
        when(dishRepository.findAllByVenueIdAndCategoryIdOrderByIdAsc(OWN, 20L)).thenReturn(List.of());

        assertThat(dishService.findAll(null)).extracting(DishResponse::id).containsExactly(100L);
        // категория чужой точки: фильтр всё равно по своей точке → пусто
        assertThat(dishService.findAll(20L)).isEmpty();
    }

    @Test
    void dishesCarryTheirModifierGroups() {
        Dish withGroups = dish(100L, OWN, 0L);
        Dish withoutGroups = dish(101L, OWN, 0L);
        ModifierGroupResponse porridge = new ModifierGroupResponse(5L, 100L, new LocalizedText("Ботко", "Каша"),
                ModifierType.SINGLE, 1, 1, true, 0, List.of());
        when(dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(OWN)).thenReturn(List.of(withGroups, withoutGroups));
        // группы всего списка — одним вызовом, а не по вызову на блюдо
        when(modifierLoader.forDishes(List.of(100L, 101L))).thenReturn(Map.of(100L, List.of(porridge)));
        when(dishRepository.findById(100L)).thenReturn(Optional.of(withGroups));
        when(modifierLoader.forDish(100L)).thenReturn(List.of(porridge));

        List<DishResponse> all = dishService.findAll(null);

        assertThat(all.get(0).modifierGroups()).containsExactly(porridge);
        assertThat(all.get(1).modifierGroups()).isEmpty();
        assertThat(dishService.findById(100L).modifierGroups()).containsExactly(porridge);
    }

    @Test
    void createTakesVenueFromTokenAndAppliesDefaults() {
        ownCategory();
        when(dishRepository.save(any(Dish.class))).thenAnswer(call -> call.getArgument(0));

        DishResponse result = dishService.create(request(10L, "350", null, null, null));

        assertThat(result.venueId()).isEqualTo(OWN);
        assertThat(result.categoryId()).isEqualTo(10L);
        assertThat(result.name()).isEqualTo(new LocalizedText("Лагман", "Лагман"));
        assertThat(result.description()).isNull();
        assertThat(result.tags()).isEmpty();
        assertThat(result.available()).isTrue();
        assertThat(result.modifierGroups()).isEmpty();
        // меню гостя изменилось — кэш меню своей точки сбросится после коммита
        verify(menuCache).evictAfterCommit(OWN);
    }

    @Test
    void priceAlwaysHasTwoDecimals() {
        ownCategory();
        when(dishRepository.save(any(Dish.class))).thenAnswer(call -> call.getArgument(0));

        assertThat(dishService.create(request(10L, "350", null, null, null)).price().toPlainString())
                .isEqualTo("350.00");
        assertThat(dishService.create(request(10L, "99.9", null, null, null)).price().toPlainString())
                .isEqualTo("99.90");
    }

    @Test
    void createSavesAllOptionalFields() {
        ownCategory();
        when(dishRepository.save(any(Dish.class))).thenAnswer(call -> call.getArgument(0));
        DishRequest request = new DishRequest(10L, new LocalizedText("Манты", "Манты"),
                new LocalizedText("Буу менен", "На пару"), new BigDecimal("280.50"), "325/30 г", 25,
                List.of("spicy"), false, LocalTime.of(8, 0), LocalTime.of(12, 0), null, null, List.of(), false, false);

        DishResponse result = dishService.create(request);

        assertThat(result.description()).isEqualTo(new LocalizedText("Буу менен", "На пару"));
        assertThat(result.weight()).isEqualTo("325/30 г");
        assertThat(result.prepMinutes()).isEqualTo(25);
        assertThat(result.tags()).containsExactly("spicy");
        assertThat(result.available()).isFalse();
        assertThat(result.availableFrom()).isEqualTo(LocalTime.of(8, 0));
        assertThat(result.availableTo()).isEqualTo(LocalTime.of(12, 0));
    }

    @Test
    void categoryOfOtherVenueOrUnknownIs400() {
        when(categoryRepository.findById(20L)).thenReturn(Optional.of(category(20L, FOREIGN)));
        when(categoryRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> dishService.create(request(20L, "350", null, null, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Категория с id 20 не найдена в вашей точке");
        assertThatThrownBy(() -> dishService.create(request(99L, "350", null, null, null)))
                .isInstanceOf(BadRequestException.class);
        verify(dishRepository, never()).save(any());
    }

    @Test
    void updateWithCurrentVersionChangesFieldsAndFlushes() {
        when(dishRepository.findById(100L)).thenReturn(Optional.of(dish(100L, OWN, 3L)));
        ownCategory();

        DishResponse result = dishService.update(100L, request(10L, "400.00", 3L, List.of("vegetarian"), true));

        assertThat(result.price().toPlainString()).isEqualTo("400.00");
        assertThat(result.tags()).containsExactly("vegetarian");
        verify(dishRepository).flush();
        verify(menuCache).evictAfterCommit(OWN);
    }

    @Test
    void updateWithoutVersionIs400() {
        when(dishRepository.findById(100L)).thenReturn(Optional.of(dish(100L, OWN, 3L)));

        assertThatThrownBy(() -> dishService.update(100L, request(10L, "400", null, null, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("version");
    }

    @Test
    void updateWithStaleVersionIs409AndChangesNothing() {
        Dish dish = dish(100L, OWN, 3L);
        when(dishRepository.findById(100L)).thenReturn(Optional.of(dish));

        assertThatThrownBy(() -> dishService.update(100L, request(10L, "999", 2L, null, null)))
                .isInstanceOf(ConflictException.class);
        assertThat(dish.getPrice()).isEqualByComparingTo("350.00");
        verify(dishRepository, never()).flush();
    }

    @Test
    void updateCannotMoveDishToCategoryOfOtherVenue() {
        when(dishRepository.findById(100L)).thenReturn(Optional.of(dish(100L, OWN, 3L)));
        when(categoryRepository.findById(20L)).thenReturn(Optional.of(category(20L, FOREIGN)));

        assertThatThrownBy(() -> dishService.update(100L, request(20L, "350", 3L, null, null)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void unknownIdIs404ForGetUpdateDelete() {
        when(dishRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> dishService.findById(999L))
                .isInstanceOf(NotFoundException.class).hasMessageContaining("999");
        assertThatThrownBy(() -> dishService.update(999L, request(10L, "1", 0L, null, null)))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> dishService.delete(999L)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void foreignDishIs403ForGetUpdateDelete() {
        Dish foreign = dish(200L, FOREIGN, 0L);
        when(dishRepository.findById(200L)).thenReturn(Optional.of(foreign));

        assertThatThrownBy(() -> dishService.findById(200L)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> dishService.update(200L, request(10L, "1", 0L, null, null)))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> dishService.delete(200L)).isInstanceOf(ForbiddenException.class);
        assertThat(foreign.getPrice()).isEqualByComparingTo("350.00");
        verify(dishRepository, never()).delete(any());
    }

    @Test
    void ownDishIsDeletedTogetherWithItsPhoto() {
        Dish own = dish(100L, OWN, 0L);
        own.setImageUrl("/files/dishes/old.png");
        when(dishRepository.findById(100L)).thenReturn(Optional.of(own));

        dishService.delete(100L);

        verify(dishRepository).delete(own);
        // сразу не удаляем: файл сотрётся только после коммита транзакции
        verify(fileStorage).deleteAfterCommit("/files/dishes/old.png");
        verify(fileStorage, never()).delete(any());
        verify(menuCache).evictAfterCommit(OWN);
    }

    @Test
    void dishInComboIsNotDeletedAndConflictNamesTheCombos() {
        Dish own = dish(100L, OWN, 0L);
        own.setImageUrl("/files/dishes/old.png");
        when(dishRepository.findById(100L)).thenReturn(Optional.of(own));
        when(dishRepository.findComboNamesByDishId(100L)).thenReturn(List.of("Бизнес-ланч", "Обед"));

        assertThatThrownBy(() -> dishService.delete(100L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Блюдо входит в комбо «Бизнес-ланч», «Обед»: сначала уберите его из комбо или выключите блюдо");

        verify(dishRepository, never()).delete(any());
        verify(fileStorage, never()).deleteAfterCommit(any());
        verify(audit, never()).record(any(), any(), any(), any());
        verify(menuCache, never()).evictAfterCommit(any());
    }

    @Test
    void uploadImageStoresFileReplacesOldPhotoAndFlushes() {
        Dish own = dish(100L, OWN, 0L);
        own.setImageUrl("/files/dishes/old.png");
        when(dishRepository.findById(100L)).thenReturn(Optional.of(own));
        MockMultipartFile file = new MockMultipartFile("file", "lagman.png", "image/png", new byte[] {1});
        when(fileStorage.saveImage("dishes", file)).thenReturn("/files/dishes/new.png");

        DishResponse result = dishService.uploadImage(100L, file);

        assertThat(result.imageUrl()).isEqualTo("/files/dishes/new.png");
        verify(dishRepository).flush();
        // старое — после коммита, новое — если транзакция откатится
        verify(fileStorage).deleteAfterCommit("/files/dishes/old.png");
        verify(fileStorage).deleteOnRollback("/files/dishes/new.png");
        verify(fileStorage, never()).delete(any());
        verify(menuCache).evictAfterCommit(OWN);
        // уменьшенную копию сделает Thumbnails после коммита
        verify(events).publishEvent(new ImageSaved("/files/dishes/new.png"));
    }

    @Test
    void uploadImageForForeignOrUnknownDishSavesNothing() {
        when(dishRepository.findById(200L)).thenReturn(Optional.of(dish(200L, FOREIGN, 0L)));
        when(dishRepository.findById(999L)).thenReturn(Optional.empty());
        MockMultipartFile file = new MockMultipartFile("file", "x.png", "image/png", new byte[] {1});

        assertThatThrownBy(() -> dishService.uploadImage(200L, file)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> dishService.uploadImage(999L, file)).isInstanceOf(NotFoundException.class);
        verify(fileStorage, never()).saveImage(any(), any());
        verify(menuCache, never()).evictAfterCommit(any());
    }

    private void ownCategory() {
        when(categoryRepository.findById(10L)).thenReturn(Optional.of(category(10L, OWN)));
    }

    private static Category category(Long id, long venueId) {
        Category category = new Category();
        ReflectionTestUtils.setField(category, "id", id);
        category.setVenueId(venueId);
        return category;
    }

    /** BK-07: стоп-лист своего блюда — available меняется, UPDATE сразу (новая version в ответе), кэш меню сброшен. */
    @Test
    void setAvailabilityPutsOwnDishOnStopListAndClearsMenuCache() {
        Dish dish = dish(100L, OWN, 3L);
        when(dishRepository.findById(100L)).thenReturn(Optional.of(dish));

        DishResponse stopped = dishService.setAvailability(100L, false);

        assertThat(stopped.available()).isFalse();
        assertThat(dish.isAvailable()).isFalse();
        verify(dishRepository).flush();
        verify(menuCache).evictAfterCommit(OWN);

        assertThat(dishService.setAvailability(100L, true).available()).isTrue();
    }

    @Test
    void setAvailabilityOfForeignOrMissingDishChangesNothing() {
        Dish foreign = dish(200L, FOREIGN, 0L);
        when(dishRepository.findById(200L)).thenReturn(Optional.of(foreign));
        when(dishRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> dishService.setAvailability(200L, false)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> dishService.setAvailability(999L, false)).isInstanceOf(NotFoundException.class);
        assertThat(foreign.isAvailable()).isTrue();
        verify(menuCache, never()).evictAfterCommit(any());
    }

    private static Dish dish(Long id, long venueId, Long version) {
        Dish dish = new Dish();
        ReflectionTestUtils.setField(dish, "id", id);
        ReflectionTestUtils.setField(dish, "version", version);
        dish.setVenueId(venueId);
        dish.setCategoryId(10L);
        dish.setNameKg("Лагман");
        dish.setNameRu("Лагман");
        dish.setPrice(new BigDecimal("350.00"));
        dish.setPrepMinutes(20);
        return dish;
    }

    private static DishRequest request(Long categoryId, String price, Long version, List<String> tags,
            Boolean available) {
        return new DishRequest(categoryId, new LocalizedText("Лагман", "Лагман"), null, new BigDecimal(price), null,
                20, tags, available, null, null, version, null, List.of(), false, false);
    }
}
