package kg.foodcity.core.modifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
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
import kg.foodcity.core.modifier.dto.ModifierOptionRequest;
import kg.foodcity.core.modifier.dto.ModifierOptionResponse;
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
 * Unit-тест сервиса вариантов: точка варианта — по цепочке вариант → группа → блюдо.
 * Группы 5 и 6 — блюд своей точки {@value #OWN}, группа 8 — блюда чужой точки, группы 999 нет.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT) // группы и блюда заводим для всех тестов сразу
class ModifierOptionServiceTest {

    static final long OWN = 1L;
    static final long FOREIGN = 2L;

    @Mock
    ModifierOptionRepository optionRepository;

    @Mock
    ModifierGroupRepository groupRepository;

    @Mock
    DishRepository dishRepository;

    @Mock
    MenuCache menuCache;

    @Spy
    OwnershipGuard ownershipGuard = new OwnershipGuard();

    @InjectMocks
    ModifierOptionService optionService;

    @BeforeEach
    void loginAsManagerOfOwnVenue() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "HS256")
                .claim("role", "VENUE_MANAGER").claim("venueId", OWN).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        when(dishRepository.findById(100L)).thenReturn(Optional.of(dish(100L, OWN)));
        when(dishRepository.findById(200L)).thenReturn(Optional.of(dish(200L, FOREIGN)));
        when(groupRepository.findById(5L)).thenReturn(Optional.of(ModifierGroupServiceTest.group(5L, 100L)));
        when(groupRepository.findById(6L)).thenReturn(Optional.of(ModifierGroupServiceTest.group(6L, 100L)));
        when(groupRepository.findById(8L)).thenReturn(Optional.of(ModifierGroupServiceTest.group(8L, 200L)));
        when(groupRepository.findById(999L)).thenReturn(Optional.empty());
        when(optionRepository.save(any(ModifierOption.class))).thenAnswer(call -> call.getArgument(0));
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createKeepsMoneyWithTwoDecimalsAndIsAvailableByDefault() {
        ModifierOptionResponse mint = optionService.create(request(5L, "30", null));

        assertThat(mint.priceDelta()).isEqualByComparingTo("30.00");
        assertThat(mint.priceDelta().scale()).isEqualTo(2);
        assertThat(mint.available()).isTrue();
        assertThat(mint.groupId()).isEqualTo(5L);
        assertThat(mint.name()).isEqualTo(new LocalizedText("Жалбыз", "Мята"));
        // меню гостя изменилось — кэш меню своей точки сбросится после коммита
        verify(menuCache).evictAfterCommit(OWN);
    }

    @Test
    void zeroPriceDeltaIsAllowed() {
        // «Каша: рисовая» — выбор без доплаты
        assertThat(optionService.create(request(5L, "0", true)).priceDelta()).isEqualByComparingTo("0.00");
    }

    @Test
    void createInForeignGroupIs403AndInMissingGroupIs400() {
        assertThatThrownBy(() -> optionService.create(request(8L, "30", null))).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> optionService.create(request(999L, "30", null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Группа модификаторов с id 999 не найдена");
        verify(optionRepository, never()).save(any());
        verify(menuCache, never()).evictAfterCommit(any());
    }

    @Test
    void listOfOwnGroupMissingGroupAndForeignGroup() {
        when(optionRepository.findAllByGroupIdOrderBySortOrderAscIdAsc(5L)).thenReturn(List.of(option(50L, 5L)));

        assertThat(optionService.findAllByGroup(5L)).extracting(ModifierOptionResponse::id).containsExactly(50L);
        assertThat(optionService.findAllByGroup(999L)).isEmpty();
        assertThatThrownBy(() -> optionService.findAllByGroup(8L)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void missingOptionIs404() {
        when(optionRepository.findById(51L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> optionService.findById(51L))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Вариант модификатора с id 51 не найден");
    }

    @Test
    void optionOfForeignDishIs403ForReadUpdateAndDelete() {
        when(optionRepository.findById(80L)).thenReturn(Optional.of(option(80L, 8L)));

        assertThatThrownBy(() -> optionService.findById(80L)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> optionService.update(80L, request(5L, "30", null)))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> optionService.delete(80L)).isInstanceOf(ForbiddenException.class);
        verify(optionRepository, never()).delete(any());
    }

    @Test
    void updatePutsOptionOnStopListAndCanMoveItToAnotherOwnGroup() {
        ModifierOption option = option(50L, 5L);
        when(optionRepository.findById(50L)).thenReturn(Optional.of(option));

        ModifierOptionResponse updated = optionService.update(50L, request(6L, "70.5", false));

        assertThat(updated.available()).isFalse();
        assertThat(updated.groupId()).isEqualTo(6L);
        assertThat(updated.priceDelta()).isEqualByComparingTo("70.50");
        verify(optionRepository).flush();
        verify(menuCache).evictAfterCommit(OWN);

        assertThatThrownBy(() -> optionService.update(50L, request(8L, "70", false)))
                .isInstanceOf(ForbiddenException.class);
        assertThat(option.getGroupId()).isEqualTo(6L);
    }

    @Test
    void ownOptionIsDeleted() {
        ModifierOption option = option(50L, 5L);
        when(optionRepository.findById(50L)).thenReturn(Optional.of(option));

        optionService.delete(50L);

        verify(optionRepository).delete(option);
        verify(optionRepository).flush();
        verify(menuCache).evictAfterCommit(OWN);
    }

    /** BK-07: стоп-лист меняет только available — название, доплата и группа остаются; кэш меню сброшен. */
    @Test
    void setAvailabilityChangesOnlyAvailableAndClearsMenuCache() {
        ModifierOption millet = option(50L, 5L);
        when(optionRepository.findById(50L)).thenReturn(Optional.of(millet));

        ModifierOptionResponse stopped = optionService.setAvailability(50L, false);

        assertThat(stopped.available()).isFalse();
        assertThat(stopped.groupId()).isEqualTo(5L);
        assertThat(stopped.name()).isEqualTo(new LocalizedText("Жалбыз", "Мята"));
        assertThat(stopped.priceDelta()).isEqualByComparingTo("30.00");
        verify(optionRepository).flush();
        verify(menuCache).evictAfterCommit(OWN);

        assertThat(optionService.setAvailability(50L, true).available()).isTrue();
    }

    @Test
    void setAvailabilityOfForeignOrMissingOptionChangesNothing() {
        ModifierOption foreign = option(80L, 8L);
        when(optionRepository.findById(80L)).thenReturn(Optional.of(foreign));
        when(optionRepository.findById(51L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> optionService.setAvailability(80L, false)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> optionService.setAvailability(51L, false)).isInstanceOf(NotFoundException.class);
        assertThat(foreign.isAvailable()).isTrue();
        verify(menuCache, never()).evictAfterCommit(any());
    }

    private static ModifierOptionRequest request(Long groupId, String priceDelta, Boolean available) {
        return new ModifierOptionRequest(groupId, new LocalizedText("Жалбыз", "Мята"), new BigDecimal(priceDelta),
                available, 0);
    }

    private static Dish dish(Long id, long venueId) {
        Dish dish = new Dish();
        ReflectionTestUtils.setField(dish, "id", id);
        dish.setVenueId(venueId);
        return dish;
    }

    static ModifierOption option(Long id, Long groupId) {
        ModifierOption option = new ModifierOption();
        ReflectionTestUtils.setField(option, "id", id);
        option.setGroupId(groupId);
        option.setNameKg("Жалбыз");
        option.setNameRu("Мята");
        option.setPriceDelta(new BigDecimal("30.00"));
        return option;
    }
}
