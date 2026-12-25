package kg.foodcity.core.category;

import java.util.List;
import kg.foodcity.core.category.dto.CategoryRequest;
import kg.foodcity.core.category.dto.CategoryResponse;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.security.OwnershipGuard;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.menu.MenuCache;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Вся логика категорий меню. Менеджер видит и меняет только категории своей точки (ТЗ §4):
 * точку новой категории берём из токена, у существующей — сверяем с токеном через {@link OwnershipGuard}.
 */
@Service
@Transactional(readOnly = true)
public class CategoryService {

    private static final String HAS_DISHES =
            "В категории есть блюда, сначала удалите их или перенесите в другую категорию";

    private final CategoryRepository categoryRepository;
    private final DishRepository dishRepository;
    private final OwnershipGuard ownershipGuard;
    private final MenuCache menuCache;

    public CategoryService(CategoryRepository categoryRepository, DishRepository dishRepository,
            OwnershipGuard ownershipGuard, MenuCache menuCache) {
        this.categoryRepository = categoryRepository;
        this.dishRepository = dishRepository;
        this.ownershipGuard = ownershipGuard;
        this.menuCache = menuCache;
    }

    /** Категории только своей точки: чужие в список не попадают вовсе. */
    public List<CategoryResponse> findAll() {
        return categoryRepository.findAllByVenueIdOrderBySortOrderAscIdAsc(ownershipGuard.currentVenueId()).stream()
                .map(CategoryResponse::from)
                .toList();
    }

    public CategoryResponse findById(Long id) {
        return CategoryResponse.from(getOwnCategory(id));
    }

    @Transactional
    public CategoryResponse create(CategoryRequest request) {
        Category category = new Category();
        // точка — из токена, не из запроса
        category.setVenueId(ownershipGuard.currentVenueId());
        apply(request, category);
        // меню гостя изменилось — кэш меню этой точки сбросится после коммита (BK-06)
        menuCache.evictAfterCommit(category.getVenueId());
        return CategoryResponse.from(categoryRepository.save(category));
    }

    @Transactional
    public CategoryResponse update(Long id, CategoryRequest request) {
        Category category = getOwnCategory(id);
        apply(request, category);
        menuCache.evictAfterCommit(category.getVenueId());
        return CategoryResponse.from(category);
    }

    @Transactional
    public void delete(Long id) {
        Category category = getOwnCategory(id);
        if (dishRepository.existsByCategoryId(id)) {
            throw new ConflictException(HAS_DISHES);
        }
        try {
            categoryRepository.delete(category);
            // DELETE сейчас, а не при коммите. Если между проверкой и удалением кто-то добавил блюдо,
            // внешний ключ dish → category не даст удалить: отвечаем тем же 409, а не 500
            categoryRepository.flush();
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException(HAS_DISHES);
        }
        menuCache.evictAfterCommit(category.getVenueId());
    }

    /** Нет такой категории → 404; категория другой точки → 403. */
    private Category getOwnCategory(Long id) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Категория с id " + id + " не найдена"));
        ownershipGuard.checkVenue(category.getVenueId());
        return category;
    }

    private static void apply(CategoryRequest request, Category category) {
        category.setNameKg(request.name().kg());
        category.setNameRu(request.name().ru());
        category.setStation(request.station());
        category.setSortOrder(request.sortOrder());
    }
}
