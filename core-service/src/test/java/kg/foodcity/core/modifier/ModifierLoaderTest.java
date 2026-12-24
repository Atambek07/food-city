package kg.foodcity.core.modifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import kg.foodcity.core.modifier.dto.ModifierGroupResponse;
import kg.foodcity.core.modifier.dto.ModifierOptionResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Сборка групп с вариантами: пачкой, без запроса на каждую группу, порядок из БД сохраняется. */
@ExtendWith(MockitoExtension.class)
class ModifierLoaderTest {

    @Mock
    ModifierGroupRepository groupRepository;

    @Mock
    ModifierOptionRepository optionRepository;

    @InjectMocks
    ModifierLoader loader;

    @Test
    void groupsOfSeveralDishesAreLoadedInTwoQueries() {
        // блюдо 100: «Вкус» (5) и «Объём» (6); блюдо 101: «Добавки» (7) без вариантов
        when(groupRepository.findAllByDishIdInOrderBySortOrderAscIdAsc(List.of(100L, 101L, 102L))).thenReturn(List.of(
                ModifierGroupServiceTest.group(5L, 100L),
                ModifierGroupServiceTest.group(7L, 101L),
                ModifierGroupServiceTest.group(6L, 100L)));
        when(optionRepository.findAllByGroupIdInOrderBySortOrderAscIdAsc(List.of(5L, 7L, 6L))).thenReturn(List.of(
                ModifierOptionServiceTest.option(51L, 5L),
                ModifierOptionServiceTest.option(60L, 6L),
                ModifierOptionServiceTest.option(52L, 5L)));

        Map<Long, List<ModifierGroupResponse>> byDish = loader.forDishes(List.of(100L, 101L, 102L));

        assertThat(byDish.get(100L)).extracting(ModifierGroupResponse::id).containsExactly(5L, 6L);
        assertThat(byDish.get(100L).get(0).options()).extracting(ModifierOptionResponse::id).containsExactly(51L, 52L);
        assertThat(byDish.get(100L).get(1).options()).extracting(ModifierOptionResponse::id).containsExactly(60L);
        assertThat(byDish.get(101L).get(0).options()).isEmpty();
        // у блюда без групп ключа нет — DishService подставит пустой список
        assertThat(byDish).doesNotContainKey(102L);
    }

    @Test
    void noDishesMeansNoQueries() {
        assertThat(loader.forDishes(List.of())).isEmpty();
        verifyNoInteractions(groupRepository, optionRepository);
    }

    @Test
    void dishWithoutGroupsDoesNotQueryOptions() {
        when(groupRepository.findAllByDishIdOrderBySortOrderAscIdAsc(100L)).thenReturn(List.of());

        assertThat(loader.forDish(100L)).isEmpty();
        verify(optionRepository, never()).findAllByGroupIdInOrderBySortOrderAscIdAsc(any());
    }

    @Test
    void oneGroupWithItsOptions() {
        when(optionRepository.findAllByGroupIdOrderBySortOrderAscIdAsc(5L))
                .thenReturn(List.of(ModifierOptionServiceTest.option(51L, 5L)));

        ModifierGroupResponse group = loader.forGroup(ModifierGroupServiceTest.group(5L, 100L));

        assertThat(group.options()).extracting(ModifierOptionResponse::priceDelta).containsExactly(
                new BigDecimal("30.00"));
    }
}
