package kg.foodcity.core.modifier;

import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.security.OwnershipGuard;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.menu.MenuCache;
import kg.foodcity.core.modifier.dto.ModifierOptionRequest;
import kg.foodcity.core.modifier.dto.ModifierOptionResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Логика вариантов модификаторов. Точку варианта узнаём по цепочке вариант → группа → блюдо (ТЗ §4).
 * Правила владения те же, что у групп: группа в теле запроса чужой точки → 403, несуществующая → 400;
 * список по чужой группе → 403, по несуществующей → пустой список.
 */
@Service
@Transactional(readOnly = true)
public class ModifierOptionService {

    private final ModifierOptionRepository optionRepository;
    private final ModifierGroupRepository groupRepository;
    private final DishRepository dishRepository;
    private final OwnershipGuard ownershipGuard;
    private final MenuCache menuCache;

    public ModifierOptionService(ModifierOptionRepository optionRepository, ModifierGroupRepository groupRepository,
            DishRepository dishRepository, OwnershipGuard ownershipGuard, MenuCache menuCache) {
        this.optionRepository = optionRepository;
        this.groupRepository = groupRepository;
        this.dishRepository = dishRepository;
        this.ownershipGuard = ownershipGuard;
        this.menuCache = menuCache;
    }

    /** Варианты группы (и в стоп-листе тоже). Группы нет → пустой список; группа другой точки → 403. */
    public List<ModifierOptionResponse> findAllByGroup(Long groupId) {
        Optional<ModifierGroup> group = groupRepository.findById(groupId);
        if (group.isEmpty()) {
            return List.of();
        }
        checkOwnGroup(group.get());
        return optionRepository.findAllByGroupIdOrderBySortOrderAscIdAsc(groupId).stream()
                .map(ModifierOptionResponse::from).toList();
    }

    public ModifierOptionResponse findById(Long id) {
        return ModifierOptionResponse.from(getOwnOption(id));
    }

    @Transactional
    public ModifierOptionResponse create(ModifierOptionRequest request) {
        requireOwnGroup(request.groupId());
        ModifierOption option = new ModifierOption();
        apply(request, option);
        menuChanged();
        return ModifierOptionResponse.from(optionRepository.save(option));
    }

    /** В том числе стоп-лист варианта: {@code available = false}. Группу можно сменить на группу своей точки. */
    @Transactional
    public ModifierOptionResponse update(Long id, ModifierOptionRequest request) {
        ModifierOption option = getOwnOption(id);
        requireOwnGroup(request.groupId());
        apply(request, option);
        optionRepository.flush();
        menuChanged();
        return ModifierOptionResponse.from(option);
    }

    /**
     * Стоп-лист варианта (BK-07): повар или менеджер своей точки одной кнопкой ставит вариант на стоп
     * ({@code false}, например закончилась пшённая крупа) или возвращает ({@code true}). Остальные поля не трогаем —
     * в отличие от PUT, повару не нужно присылать название и доплату. Чужая точка → 403. Кэш меню сбрасывается.
     */
    @Transactional
    public ModifierOptionResponse setAvailability(Long id, boolean available) {
        ModifierOption option = getOwnOption(id);
        option.setAvailable(available);
        optionRepository.flush();
        menuChanged();
        return ModifierOptionResponse.from(option);
    }

    @Transactional
    public void delete(Long id) {
        optionRepository.delete(getOwnOption(id));
        optionRepository.flush();
        menuChanged();
    }

    /**
     * Меню гостя изменилось — кэш меню точки сбросится после коммита (BK-06). Владение уже проверено:
     * группа варианта — блюда точки из токена, поэтому точку берём из токена.
     */
    private void menuChanged() {
        menuCache.evictAfterCommit(ownershipGuard.currentVenueId());
    }

    /** Нет такого варианта → 404; вариант блюда другой точки → 403. */
    private ModifierOption getOwnOption(Long id) {
        ModifierOption option = optionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Вариант модификатора с id " + id + " не найден"));
        // группа есть всегда (внешний ключ)
        checkOwnGroup(groupRepository.findById(option.getGroupId()).orElseThrow());
        return option;
    }

    /** Группа из тела запроса: нет такой → 400, группа другой точки → 403. */
    private void requireOwnGroup(Long groupId) {
        ModifierGroup group = groupRepository.findById(groupId)
                .orElseThrow(() -> new BadRequestException("Группа модификаторов с id " + groupId + " не найдена"));
        checkOwnGroup(group);
    }

    /** Точка группы — точка её блюда; чужая → 403. */
    private void checkOwnGroup(ModifierGroup group) {
        ownershipGuard.checkVenue(dishRepository.findById(group.getDishId()).map(Dish::getVenueId).orElse(null));
    }

    private static void apply(ModifierOptionRequest request, ModifierOption option) {
        option.setGroupId(request.groupId());
        option.setNameKg(request.name().kg());
        option.setNameRu(request.name().ru());
        // всегда 2 знака: "30" сохранится и вернётся как "30.00" (больше 2 знаков не пропустит @Digits)
        option.setPriceDelta(request.priceDelta().setScale(2, RoundingMode.HALF_UP));
        option.setAvailable(request.available() == null || request.available());
        option.setSortOrder(request.sortOrder());
    }
}
