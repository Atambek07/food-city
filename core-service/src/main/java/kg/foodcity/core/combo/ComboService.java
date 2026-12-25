package kg.foodcity.core.combo;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import kg.foodcity.core.combo.dto.ComboRequest;
import kg.foodcity.core.combo.dto.ComboResponse;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.security.OwnershipGuard;
import kg.foodcity.core.menu.MenuCache;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Комбо менеджера точки (ТЗ §6.2, С8; AT-14a). Только своя точка: точка из токена, чужое комбо → 403, нет → 404.
 * В слотах — только блюда своей точки, иначе 400. Изменение сбрасывает кэш меню точки после коммита.
 */
@Service
@Transactional(readOnly = true)
public class ComboService {

    private final ComboRepository comboRepository;
    private final OwnershipGuard ownershipGuard;
    private final MenuCache menuCache;

    public ComboService(ComboRepository comboRepository, OwnershipGuard ownershipGuard, MenuCache menuCache) {
        this.comboRepository = comboRepository;
        this.ownershipGuard = ownershipGuard;
        this.menuCache = menuCache;
    }

    public List<ComboResponse> findAll() {
        return comboRepository.findByVenue(ownershipGuard.currentVenueId());
    }

    public ComboResponse findById(Long id) {
        return getOwn(id);
    }

    @Transactional
    public ComboResponse create(ComboRequest request) {
        Long venueId = ownershipGuard.currentVenueId();
        check(request, venueId);
        Long id = comboRepository.insert(venueId, request);
        menuCache.evictAfterCommit(venueId);
        return comboRepository.findById(id).orElseThrow();
    }

    @Transactional
    public ComboResponse update(Long id, ComboRequest request) {
        ComboResponse combo = getOwn(id);
        check(request, combo.venueId());
        comboRepository.update(id, request);
        menuCache.evictAfterCommit(combo.venueId());
        return comboRepository.findById(id).orElseThrow();
    }

    @Transactional
    public void delete(Long id) {
        ComboResponse combo = getOwn(id);
        comboRepository.delete(id);
        menuCache.evictAfterCommit(combo.venueId());
    }

    /** Пустое окно и блюда чужой или несуществующей точки → 400. */
    private void check(ComboRequest request, Long venueId) {
        if (request.activeFrom() != null && Objects.equals(request.activeFrom(), request.activeTo())) {
            throw new BadRequestException("Начало и конец окна комбо совпадают — комбо не будет видно никогда");
        }
        Set<Long> dishIds = new HashSet<>();
        request.slots().forEach(slot -> dishIds.addAll(slot.dishIds()));
        if (comboRepository.countDishesOfVenue(dishIds, venueId) != dishIds.size()) {
            throw new BadRequestException("В комбо можно добавить только блюда своей точки");
        }
    }

    private ComboResponse getOwn(Long id) {
        ComboResponse combo = comboRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Комбо с id " + id + " не найдено"));
        ownershipGuard.checkVenue(combo.venueId());
        return combo;
    }
}
