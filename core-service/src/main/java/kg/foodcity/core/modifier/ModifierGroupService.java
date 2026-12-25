package kg.foodcity.core.modifier;

import java.util.List;
import java.util.Optional;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.security.OwnershipGuard;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.menu.MenuCache;
import kg.foodcity.core.modifier.dto.ModifierGroupRequest;
import kg.foodcity.core.modifier.dto.ModifierGroupResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Логика групп модификаторов. Менеджер работает только с группами блюд своей точки (ТЗ §4): точку группы
 * узнаём через её блюдо. Правила структуры (ТЗ §6.2) проверяем здесь, до записи, — с понятным текстом 400.
 * <p>
 * Решения Атамбека по BK-05: блюдо в теле запроса чужой точки → 403, несуществующее → 400; список по чужому
 * блюду → 403, по несуществующему → пустой список; PUT может перенести группу на другое блюдо своей точки.
 */
@Service
@Transactional(readOnly = true)
public class ModifierGroupService {

    private final ModifierGroupRepository groupRepository;
    private final DishRepository dishRepository;
    private final OwnershipGuard ownershipGuard;
    private final ModifierLoader modifierLoader;
    private final MenuCache menuCache;

    public ModifierGroupService(ModifierGroupRepository groupRepository, DishRepository dishRepository,
            OwnershipGuard ownershipGuard, ModifierLoader modifierLoader, MenuCache menuCache) {
        this.groupRepository = groupRepository;
        this.dishRepository = dishRepository;
        this.ownershipGuard = ownershipGuard;
        this.modifierLoader = modifierLoader;
        this.menuCache = menuCache;
    }

    /** Группы блюда с вариантами. Блюда нет → пустой список; блюдо другой точки → 403. */
    public List<ModifierGroupResponse> findAllByDish(Long dishId) {
        Optional<Dish> dish = dishRepository.findById(dishId);
        if (dish.isEmpty()) {
            return List.of();
        }
        ownershipGuard.checkVenue(dish.get().getVenueId());
        return modifierLoader.forDish(dishId);
    }

    public ModifierGroupResponse findById(Long id) {
        return modifierLoader.forGroup(getOwnGroup(id));
    }

    @Transactional
    public ModifierGroupResponse create(ModifierGroupRequest request) {
        requireOwnDish(request.dishId());
        checkStructure(request);
        ModifierGroup group = new ModifierGroup();
        apply(request, group);
        menuChanged();
        // у новой группы вариантов ещё нет — их добавляют через /api/manage/modifier-options
        return ModifierGroupResponse.from(groupRepository.save(group), List.of());
    }

    @Transactional
    public ModifierGroupResponse update(Long id, ModifierGroupRequest request) {
        ModifierGroup group = getOwnGroup(id);
        // блюдо можно сменить, но только на блюдо своей точки
        requireOwnDish(request.dishId());
        checkStructure(request);
        apply(request, group);
        // UPDATE сейчас: если БД что-то отклонит, ошибка будет здесь, а не после ответа клиенту
        groupRepository.flush();
        menuChanged();
        return modifierLoader.forGroup(group);
    }

    /** Варианты группы удаляет сама БД (ON DELETE CASCADE в V6). */
    @Transactional
    public void delete(Long id) {
        groupRepository.delete(getOwnGroup(id));
        groupRepository.flush();
        menuChanged();
    }

    /**
     * Меню гостя изменилось — кэш меню точки сбросится после коммита (BK-06). Владение уже проверено:
     * блюдо группы — точки из токена, поэтому точку берём из токена.
     */
    private void menuChanged() {
        menuCache.evictAfterCommit(ownershipGuard.currentVenueId());
    }

    /**
     * Правила структуры группы (ТЗ §6.2). Поля по отдельности уже проверил Bean Validation
     * (minSelect ≥ 0, maxSelect ≥ 1), здесь — правила, которые связывают несколько полей.
     */
    static void checkStructure(ModifierGroupRequest request) {
        if (request.type() == ModifierType.SINGLE && request.maxSelect() != 1) {
            throw new BadRequestException("В группе SINGLE гость выбирает один вариант: maxSelect должен быть 1");
        }
        if (request.minSelect() > request.maxSelect()) {
            throw new BadRequestException("minSelect не может быть больше maxSelect");
        }
        if (request.required() && request.minSelect() < 1) {
            throw new BadRequestException("Обязательная группа: minSelect должен быть не меньше 1");
        }
    }

    /** Нет такой группы → 404; группа блюда другой точки → 403. */
    private ModifierGroup getOwnGroup(Long id) {
        ModifierGroup group = groupRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Группа модификаторов с id " + id + " не найдена"));
        // блюдо есть всегда (внешний ключ), его точка — точка группы
        ownershipGuard.checkVenue(dishRepository.findById(group.getDishId()).map(Dish::getVenueId).orElse(null));
        return group;
    }

    /** Блюдо из тела запроса: нет такого → 400, блюдо другой точки → 403. */
    private void requireOwnDish(Long dishId) {
        Dish dish = dishRepository.findById(dishId)
                .orElseThrow(() -> new BadRequestException("Блюдо с id " + dishId + " не найдено"));
        ownershipGuard.checkVenue(dish.getVenueId());
    }

    private static void apply(ModifierGroupRequest request, ModifierGroup group) {
        group.setDishId(request.dishId());
        group.setNameKg(request.name().kg());
        group.setNameRu(request.name().ru());
        group.setType(request.type());
        group.setMinSelect(request.minSelect());
        group.setMaxSelect(request.maxSelect());
        group.setRequired(request.required());
        group.setSortOrder(request.sortOrder());
    }
}
