package kg.foodcity.core.dish;

import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kg.foodcity.core.audit.AuditService;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.security.OwnershipGuard;
import kg.foodcity.core.dish.dto.DishRequest;
import kg.foodcity.core.dish.dto.DishResponse;
import kg.foodcity.core.file.FileStorage;
import kg.foodcity.core.file.ImageSaved;
import kg.foodcity.core.menu.MenuCache;
import kg.foodcity.core.modifier.ModifierLoader;
import kg.foodcity.core.modifier.dto.ModifierGroupResponse;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Вся логика блюд. Менеджер работает только с блюдами своей точки (ТЗ §4), категория блюда — той же точки.
 * <p>
 * Изменение защищено версией: клиент присылает {@code version}, которую получил в GET. Если с тех пор блюдо
 * кто-то изменил, версии не совпадут → 409, и чужие правки не затрутся молча.
 */
@Service
@Transactional(readOnly = true)
public class DishService {

    private final DishRepository dishRepository;
    private final CategoryRepository categoryRepository;
    private final OwnershipGuard ownershipGuard;
    private final FileStorage fileStorage;
    private final ModifierLoader modifierLoader;
    private final MenuCache menuCache;

    private final AuditService audit;

    private final ApplicationEventPublisher events;

    public DishService(DishRepository dishRepository, CategoryRepository categoryRepository,
            OwnershipGuard ownershipGuard, FileStorage fileStorage, ModifierLoader modifierLoader,
            MenuCache menuCache, AuditService audit, ApplicationEventPublisher events) {
        this.events = events;
        this.audit = audit;
        this.dishRepository = dishRepository;
        this.categoryRepository = categoryRepository;
        this.ownershipGuard = ownershipGuard;
        this.fileStorage = fileStorage;
        this.modifierLoader = modifierLoader;
        this.menuCache = menuCache;
    }

    /**
     * Блюда своей точки, все — и в стоп-листе, и скрытые по расписанию (это админка, не меню гостя).
     * categoryId чужой точки вернёт пустой список: фильтр всегда идёт и по точке из токена.
     * Модификаторы всех блюд грузим пачкой — два запроса на весь список, а не по запросу на блюдо.
     */
    public List<DishResponse> findAll(Long categoryId) {
        Long venueId = ownershipGuard.currentVenueId();
        List<Dish> dishes = categoryId == null
                ? dishRepository.findAllByVenueIdOrderByCategoryIdAscIdAsc(venueId)
                : dishRepository.findAllByVenueIdAndCategoryIdOrderByIdAsc(venueId, categoryId);
        Map<Long, List<ModifierGroupResponse>> groups =
                modifierLoader.forDishes(dishes.stream().map(Dish::getId).toList());
        return dishes.stream()
                .map(dish -> DishResponse.from(dish, groups.getOrDefault(dish.getId(), List.of())))
                .toList();
    }

    public DishResponse findById(Long id) {
        return withModifiers(getOwnDish(id));
    }

    @Transactional
    public DishResponse create(DishRequest request) {
        Long venueId = ownershipGuard.currentVenueId();
        requireOwnCategory(request.categoryId(), venueId);
        Dish dish = new Dish();
        // точка — из токена, не из запроса; version в POST не нужна — её выдаст Hibernate (0)
        dish.setVenueId(venueId);
        apply(request, dish);
        // меню гостя изменилось — кэш меню этой точки сбросится после коммита (BK-06)
        menuCache.evictAfterCommit(venueId);
        Dish saved = dishRepository.save(dish);
        audit.record("DISH_CREATE", "dish", saved.getId(), Map.of("name", saved.getNameRu(), "price", saved.getPrice().toPlainString()));
        // у нового блюда групп модификаторов ещё нет
        return DishResponse.from(saved, List.of());
    }

    @Transactional
    public DishResponse update(Long id, DishRequest request) {
        Dish dish = getOwnDish(id);
        if (request.version() == null) {
            throw new BadRequestException("Укажите version — её отдаёт GET блюда");
        }
        if (!request.version().equals(dish.getVersion())) {
            throw new ConflictException("Блюдо уже изменил другой пользователь, обновите страницу");
        }
        requireOwnCategory(request.categoryId(), dish.getVenueId());
        String oldPrice = dish.getPrice().toPlainString();
        apply(request, dish);
        // цена — главное, что проверяет журнал (ТЗ v1.0 §14: несанкционированное изменение цены)
        audit.record("DISH_UPDATE", "dish", id, Map.of("name", dish.getNameRu(), "oldPrice", oldPrice,
                "price", dish.getPrice().toPlainString()));
        // UPDATE сейчас, а не при коммите: так в ответ попадёт уже новая version, и следующий PUT с ней пройдёт
        dishRepository.flush();
        menuCache.evictAfterCommit(dish.getVenueId());
        return withModifiers(dish);
    }

    /**
     * Группы и варианты модификаторов удаляет сама БД (ON DELETE CASCADE в V6). Блюдо в комбо → 409 (#117): база
     * сама убрала бы его из слота, и комбо, где в слоте было только это блюдо, молча пропало бы из меню.
     */
    @Transactional
    public void delete(Long id) {
        Dish dish = getOwnDish(id);
        List<String> combos = dishRepository.findComboNamesByDishId(id);
        if (!combos.isEmpty()) {
            String names = String.join(", ", combos.stream().map(name -> "«" + name + "»").toList());
            throw new ConflictException(
                    "Блюдо входит в комбо " + names + ": сначала уберите его из комбо или выключите блюдо");
        }
        dishRepository.delete(dish);
        dishRepository.flush();
        audit.record("DISH_DELETE", "dish", id, Map.of("name", dish.getNameRu()));
        // фото удаляем только после коммита: если удаление блюда откатится, блюдо останется с живым фото
        fileStorage.deleteAfterCommit(dish.getImageUrl());
        menuCache.evictAfterCommit(dish.getVenueId());
    }

    /**
     * Фото блюда (multipart, поле file): JPEG, PNG или WebP до 5 МБ → иначе 400. Файл ложится на диск под случайным
     * именем, в image_url — его адрес {@code /files/dishes/<uuid>.<ext>}. Старое фото удаляется.
     * version блюда растёт, как при любом изменении, — в ответе уже новая.
     * <p>
     * Файлы и БД меняются вместе: старый файл стираем только после коммита, а если транзакция откатится —
     * стираем новый. Так image_url в БД всегда указывает на файл, который есть на диске.
     */
    @Transactional
    public DishResponse uploadImage(Long id, MultipartFile file) {
        Dish dish = getOwnDish(id);
        String oldUrl = dish.getImageUrl();
        String newUrl = fileStorage.saveImage("dishes", file);
        fileStorage.deleteOnRollback(newUrl);
        dish.setImageUrl(newUrl);
        dishRepository.flush();
        fileStorage.deleteAfterCommit(oldUrl);
        // уменьшенная копия для строки меню — после коммита, в отдельном пуле (Thumbnails)
        events.publishEvent(new ImageSaved(newUrl));
        menuCache.evictAfterCommit(dish.getVenueId());
        return withModifiers(dish);
    }

    /**
     * Стоп-лист блюда (BK-07): повар или менеджер своей точки одной кнопкой ставит блюдо на стоп ({@code false})
     * или возвращает ({@code true}). В меню и поиске блюдо остаётся, но с available=false. Чужая точка → 403.
     * version растёт, как при любом изменении: если повар и менеджер сохраняют блюдо одновременно, второй получит
     * 409 (общий обработчик ошибок). Кэш меню точки сбрасывается после коммита.
     */
    @Transactional
    public DishResponse setAvailability(Long id, boolean available) {
        Dish dish = getOwnDish(id);
        dish.setAvailable(available);
        audit.record("DISH_AVAILABILITY", "dish", id, Map.of("name", dish.getNameRu(), "available", available));
        // UPDATE сейчас: в ответ попадёт уже новая version
        dishRepository.flush();
        menuCache.evictAfterCommit(dish.getVenueId());
        return withModifiers(dish);
    }

    private DishResponse withModifiers(Dish dish) {
        return DishResponse.from(dish, modifierLoader.forDish(dish.getId()));
    }

    /** Нет такого блюда → 404; блюдо другой точки → 403. */
    private Dish getOwnDish(Long id) {
        Dish dish = dishRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Блюдо с id " + id + " не найдено"));
        ownershipGuard.checkVenue(dish.getVenueId());
        return dish;
    }

    /** Категория должна существовать и быть той же точки → иначе 400. Чужую не отличаем от несуществующей. */
    private void requireOwnCategory(Long categoryId, Long venueId) {
        boolean own = categoryRepository.findById(categoryId)
                .map(category -> category.getVenueId().equals(venueId))
                .orElse(false);
        if (!own) {
            throw new BadRequestException("Категория с id " + categoryId + " не найдена в вашей точке");
        }
    }

    private static void apply(DishRequest request, Dish dish) {
        dish.setCategoryId(request.categoryId());
        dish.setNameKg(request.name().kg());
        dish.setNameRu(request.name().ru());
        dish.setDescriptionKg(request.description() == null ? null : request.description().kg());
        dish.setIngredientsKg(request.ingredients() == null ? null : request.ingredients().kg());
        dish.setIngredientsRu(request.ingredients() == null ? null : request.ingredients().ru());
        dish.setAllergens(new ArrayList<>(request.allergens()));
        dish.setNewDish(request.isNew());
        dish.setRecommended(request.isRecommended());
        dish.setDescriptionRu(request.description() == null ? null : request.description().ru());
        // всегда 2 знака: "350" сохранится и вернётся как "350.00" (больше 2 знаков не пропустит @Digits)
        dish.setPrice(request.price().setScale(2, RoundingMode.HALF_UP));
        dish.setWeight(request.weight());
        dish.setPrepMinutes(request.prepMinutes());
        dish.setTags(request.tags() == null ? new ArrayList<>() : new ArrayList<>(request.tags()));
        dish.setAvailable(request.available() == null || request.available());
        dish.setAvailableFrom(request.availableFrom());
        dish.setAvailableTo(request.availableTo());
    }
}
