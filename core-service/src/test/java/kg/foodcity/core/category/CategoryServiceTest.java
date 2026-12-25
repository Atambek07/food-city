package kg.foodcity.core.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import kg.foodcity.core.category.dto.CategoryRequest;
import kg.foodcity.core.category.dto.CategoryResponse;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.ForbiddenException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.common.security.OwnershipGuard;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.menu.MenuCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Unit-тест сервиса категорий: репозитории — mock-и, проверка владения — настоящая ({@link OwnershipGuard}
 * читает точку из токена), поэтому в каждом тесте «входит» менеджер точки {@value #OWN}.
 */
@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    static final long OWN = 1L;
    static final long FOREIGN = 2L;

    @Mock
    CategoryRepository categoryRepository;

    @Mock
    DishRepository dishRepository;

    @Mock
    MenuCache menuCache;

    @Spy
    OwnershipGuard ownershipGuard = new OwnershipGuard();

    @InjectMocks
    CategoryService categoryService;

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
    void findAllReadsOnlyOwnVenue() {
        when(categoryRepository.findAllByVenueIdOrderBySortOrderAscIdAsc(OWN))
                .thenReturn(List.of(category(10L, OWN, Station.HOT)));

        List<CategoryResponse> result = categoryService.findAll();

        assertThat(result).extracting(CategoryResponse::id).containsExactly(10L);
        verify(categoryRepository, never()).findAllByVenueIdOrderBySortOrderAscIdAsc(FOREIGN);
    }

    @Test
    void createTakesVenueFromTokenAndSavesFields() {
        when(categoryRepository.save(any(Category.class))).thenAnswer(call -> call.getArgument(0));

        CategoryResponse result = categoryService.create(request(Station.GRILL, 3));

        assertThat(result.venueId()).isEqualTo(OWN);
        assertThat(result.name()).isEqualTo(new LocalizedText("Шашлыктар", "Шашлыки"));
        assertThat(result.station()).isEqualTo(Station.GRILL);
        assertThat(result.sortOrder()).isEqualTo(3);
        // меню гостя изменилось — кэш меню своей точки сбросится после коммита
        verify(menuCache).evictAfterCommit(OWN);
    }

    @Test
    void createWithoutStationKeepsNull() {
        when(categoryRepository.save(any(Category.class))).thenAnswer(call -> call.getArgument(0));

        assertThat(categoryService.create(request(null, 0)).station()).isNull();
    }

    @Test
    void updateChangesOwnCategory() {
        when(categoryRepository.findById(10L)).thenReturn(Optional.of(category(10L, OWN, Station.HOT)));

        CategoryResponse result = categoryService.update(10L, request(Station.COLD, 5));

        assertThat(result.station()).isEqualTo(Station.COLD);
        assertThat(result.sortOrder()).isEqualTo(5);
        assertThat(result.venueId()).isEqualTo(OWN);
        verify(menuCache).evictAfterCommit(OWN);
    }

    @Test
    void unknownIdIs404ForGetUpdateDelete() {
        when(categoryRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> categoryService.findById(99L))
                .isInstanceOf(NotFoundException.class).hasMessageContaining("99");
        assertThatThrownBy(() -> categoryService.update(99L, request(null, 0)))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> categoryService.delete(99L))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void foreignCategoryIs403ForGetUpdateDelete() {
        Category foreign = category(20L, FOREIGN, Station.PIZZA);
        when(categoryRepository.findById(20L)).thenReturn(Optional.of(foreign));

        assertThatThrownBy(() -> categoryService.findById(20L)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> categoryService.update(20L, request(Station.HOT, 0)))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> categoryService.delete(20L)).isInstanceOf(ForbiddenException.class);

        // чужая категория не изменилась и не удалена, кэш чужого меню не тронут
        assertThat(foreign.getStation()).isEqualTo(Station.PIZZA);
        verify(categoryRepository, never()).delete(any());
        verify(menuCache, never()).evictAfterCommit(any());
    }

    @Test
    void categoryWithDishesIs409() {
        when(categoryRepository.findById(10L)).thenReturn(Optional.of(category(10L, OWN, Station.HOT)));
        when(dishRepository.existsByCategoryId(10L)).thenReturn(true);

        assertThatThrownBy(() -> categoryService.delete(10L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("В категории есть блюда, сначала удалите их или перенесите в другую категорию");
        verify(categoryRepository, never()).delete(any());
        verify(menuCache, never()).evictAfterCommit(any());
    }

    @Test
    void emptyCategoryIsDeleted() {
        Category own = category(10L, OWN, Station.HOT);
        when(categoryRepository.findById(10L)).thenReturn(Optional.of(own));

        categoryService.delete(10L);

        verify(categoryRepository).delete(own);
        verify(menuCache).evictAfterCommit(OWN);
    }

    @Test
    void dishAddedBetweenCheckAndDeleteIs409Not500() {
        Category own = category(10L, OWN, Station.HOT);
        when(categoryRepository.findById(10L)).thenReturn(Optional.of(own));
        // проверка «блюд нет» прошла, но при DELETE база нашла блюдо (его добавили параллельно)
        doThrow(new DataIntegrityViolationException("dish_category_fk")).when(categoryRepository).flush();

        assertThatThrownBy(() -> categoryService.delete(10L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("В категории есть блюда, сначала удалите их или перенесите в другую категорию");
    }

    @Test
    void userWithoutVenueIs403() {
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
                Jwt.withTokenValue("t").header("alg", "HS256").claim("role", "ADMIN").build()));

        assertThatThrownBy(() -> categoryService.findAll()).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> categoryService.create(request(null, 0))).isInstanceOf(ForbiddenException.class);
    }

    private static Category category(Long id, long venueId, Station station) {
        Category category = new Category();
        ReflectionTestUtils.setField(category, "id", id);
        category.setVenueId(venueId);
        category.setNameKg("Ысык тамактар");
        category.setNameRu("Горячее");
        category.setStation(station);
        return category;
    }

    private static CategoryRequest request(Station station, int sortOrder) {
        return new CategoryRequest(new LocalizedText("Шашлыктар", "Шашлыки"), station, sortOrder);
    }
}
