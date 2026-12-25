package kg.foodcity.core.modifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.ForbiddenException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.common.security.OwnershipGuard;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.menu.MenuCache;
import kg.foodcity.core.modifier.dto.ModifierGroupRequest;
import kg.foodcity.core.modifier.dto.ModifierGroupResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Unit-тест сервиса групп: репозитории — mock-и, проверка владения — настоящая, «вошёл» менеджер точки {@value #OWN}.
 * Блюда 100 и 101 — своей точки, блюдо 200 — чужой, блюда 999 нет.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT) // блюда заводим для всех тестов сразу, не каждый их читает
class ModifierGroupServiceTest {

    static final long OWN = 1L;
    static final long FOREIGN = 2L;

    @Mock
    ModifierGroupRepository groupRepository;

    @Mock
    DishRepository dishRepository;

    @Mock
    ModifierLoader modifierLoader;

    @Mock
    MenuCache menuCache;

    @Spy
    OwnershipGuard ownershipGuard = new OwnershipGuard();

    @InjectMocks
    ModifierGroupService groupService;

    @BeforeEach
    void loginAsManagerOfOwnVenue() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "HS256")
                .claim("role", "VENUE_MANAGER").claim("venueId", OWN).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        when(dishRepository.findById(100L)).thenReturn(Optional.of(dish(100L, OWN)));
        when(dishRepository.findById(101L)).thenReturn(Optional.of(dish(101L, OWN)));
        when(dishRepository.findById(200L)).thenReturn(Optional.of(dish(200L, FOREIGN)));
        when(dishRepository.findById(999L)).thenReturn(Optional.empty());
        when(groupRepository.save(any(ModifierGroup.class))).thenAnswer(call -> call.getArgument(0));
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    // ---- правила структуры (ТЗ §6.2): каждое → 400 с понятным текстом, в БД ничего не пишем ----

    @Test
    void singleWithMaxTwoIs400() {
        assertBadStructure(request(100L, ModifierType.SINGLE, 0, 2, false),
                "В группе SINGLE гость выбирает один вариант: maxSelect должен быть 1");
    }

    @Test
    void minGreaterThanMaxIs400() {
        assertBadStructure(request(100L, ModifierType.MULTI, 3, 2, false), "minSelect не может быть больше maxSelect");
    }

    @Test
    void requiredWithMinZeroIs400() {
        assertBadStructure(request(100L, ModifierType.MULTI, 0, 3, true),
                "Обязательная группа: minSelect должен быть не меньше 1");
    }

    @Test
    void examplesFromRealMenuAreAccepted() {
        // «Каша: рисовая/пшённая/овсяная» — выбрать ровно один
        ModifierGroupResponse porridge = groupService.create(request(100L, ModifierType.SINGLE, 1, 1, true));
        // «Добавки к чаю» — можно ничего, можно все шесть
        ModifierGroupResponse teaExtras = groupService.create(request(100L, ModifierType.MULTI, 0, 6, false));
        // необязательный SINGLE: «Соус» — один или ни одного
        ModifierGroupResponse sauce = groupService.create(request(100L, ModifierType.SINGLE, 0, 1, false));

        assertThat(porridge.type()).isEqualTo(ModifierType.SINGLE);
        assertThat(porridge.required()).isTrue();
        assertThat(porridge.options()).isEmpty();
        assertThat(teaExtras.maxSelect()).isEqualTo(6);
        assertThat(sauce.minSelect()).isZero();
        assertThat(porridge.name()).isEqualTo(new LocalizedText("Ботко", "Каша"));
        assertThat(porridge.dishId()).isEqualTo(100L);
        // меню гостя изменилось — кэш меню своей точки сбросится после коммита (по разу на каждую группу)
        verify(menuCache, times(3)).evictAfterCommit(OWN);
    }

    // ---- владение: блюдо в теле запроса ----

    @Test
    void createForForeignDishIs403() {
        assertThatThrownBy(() -> groupService.create(request(200L, ModifierType.SINGLE, 1, 1, true)))
                .isInstanceOf(ForbiddenException.class);
        verify(groupRepository, never()).save(any());
        verify(menuCache, never()).evictAfterCommit(any());
    }

    @Test
    void createForMissingDishIs400() {
        assertThatThrownBy(() -> groupService.create(request(999L, ModifierType.SINGLE, 1, 1, true)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Блюдо с id 999 не найдено");
        verify(groupRepository, never()).save(any());
    }

    // ---- список по блюду ----

    @Test
    void listOfOwnDishComesFromLoader() {
        ModifierGroupResponse group = ModifierGroupResponse.from(group(5L, 100L), List.of());
        when(modifierLoader.forDish(100L)).thenReturn(List.of(group));

        assertThat(groupService.findAllByDish(100L)).containsExactly(group);
    }

    @Test
    void listOfMissingDishIsEmptyAndOfForeignDishIs403() {
        assertThat(groupService.findAllByDish(999L)).isEmpty();
        assertThatThrownBy(() -> groupService.findAllByDish(200L)).isInstanceOf(ForbiddenException.class);
    }

    // ---- группа по id ----

    @Test
    void missingGroupIs404() {
        when(groupRepository.findById(7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> groupService.findById(7L))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Группа модификаторов с id 7 не найдена");
    }

    @Test
    void groupOfForeignDishIs403ForReadUpdateAndDelete() {
        when(groupRepository.findById(8L)).thenReturn(Optional.of(group(8L, 200L)));

        assertThatThrownBy(() -> groupService.findById(8L)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> groupService.update(8L, request(100L, ModifierType.SINGLE, 1, 1, true)))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> groupService.delete(8L)).isInstanceOf(ForbiddenException.class);
        verify(groupRepository, never()).delete(any());
        verify(menuCache, never()).evictAfterCommit(any());
    }

    @Test
    void updateCanMoveGroupToAnotherOwnDishButNotToForeign() {
        ModifierGroup group = group(5L, 100L);
        when(groupRepository.findById(5L)).thenReturn(Optional.of(group));

        groupService.update(5L, request(101L, ModifierType.MULTI, 0, 2, false));
        assertThat(group.getDishId()).isEqualTo(101L);
        assertThat(group.getType()).isEqualTo(ModifierType.MULTI);
        verify(groupRepository).flush();
        verify(modifierLoader).forGroup(group);
        verify(menuCache).evictAfterCommit(OWN);

        assertThatThrownBy(() -> groupService.update(5L, request(200L, ModifierType.MULTI, 0, 2, false)))
                .isInstanceOf(ForbiddenException.class);
        assertThat(group.getDishId()).isEqualTo(101L);
    }

    @Test
    void updateChecksStructureToo() {
        when(groupRepository.findById(5L)).thenReturn(Optional.of(group(5L, 100L)));

        assertThatThrownBy(() -> groupService.update(5L, request(100L, ModifierType.SINGLE, 0, 3, false)))
                .isInstanceOf(BadRequestException.class);
        verify(groupRepository, never()).flush();
    }

    @Test
    void ownGroupIsDeleted() {
        ModifierGroup group = group(5L, 100L);
        when(groupRepository.findById(5L)).thenReturn(Optional.of(group));

        groupService.delete(5L);

        verify(groupRepository).delete(group);
        verify(groupRepository).flush();
        verify(menuCache).evictAfterCommit(OWN);
    }

    @Test
    void userWithoutVenueIs403() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "HS256").claim("role", "ADMIN").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));

        assertThatThrownBy(() -> groupService.create(request(100L, ModifierType.SINGLE, 1, 1, true)))
                .isInstanceOf(ForbiddenException.class);
    }

    private void assertBadStructure(ModifierGroupRequest request, String message) {
        assertThatThrownBy(() -> groupService.create(request))
                .isInstanceOf(BadRequestException.class)
                .hasMessage(message);
        verify(groupRepository, never()).save(any());
    }

    private static ModifierGroupRequest request(Long dishId, ModifierType type, int min, int max, boolean required) {
        return new ModifierGroupRequest(dishId, new LocalizedText("Ботко", "Каша"), type, min, max, required, 0);
    }

    private static Dish dish(Long id, long venueId) {
        Dish dish = new Dish();
        ReflectionTestUtils.setField(dish, "id", id);
        dish.setVenueId(venueId);
        return dish;
    }

    static ModifierGroup group(Long id, Long dishId) {
        ModifierGroup group = new ModifierGroup();
        ReflectionTestUtils.setField(group, "id", id);
        group.setDishId(dishId);
        group.setNameKg("Ботко");
        group.setNameRu("Каша");
        group.setType(ModifierType.SINGLE);
        group.setMinSelect(1);
        group.setMaxSelect(1);
        group.setRequired(true);
        return group;
    }
}
