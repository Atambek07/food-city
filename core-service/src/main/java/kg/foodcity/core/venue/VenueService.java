package kg.foodcity.core.venue;

import java.util.List;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.venue.dto.VenueRequest;
import kg.foodcity.core.venue.dto.VenueResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Вся логика точек. Контроллер только передаёт сюда DTO, репозиторий только читает и пишет таблицу.
 * <p>
 * По умолчанию методы только читают ({@code readOnly = true}); методы, которые меняют данные,
 * помечены {@code @Transactional} отдельно: изменения либо сохраняются целиком, либо откатываются.
 */
@Service
@Transactional(readOnly = true)
public class VenueService {

    private final VenueRepository venueRepository;

    // Зависимость через конструктор: в unit-тесте подставляем mock без Spring
    public VenueService(VenueRepository venueRepository) {
        this.venueRepository = venueRepository;
    }

    public List<VenueResponse> findAll() {
        return venueRepository.findAllByOrderBySortOrderAscIdAsc().stream()
                .map(VenueResponse::from)
                .toList();
    }

    public VenueResponse findById(Long id) {
        return VenueResponse.from(getVenue(id));
    }

    /** Точка по slug — для публичного меню {@code GET /api/venues/{slug}/menu} (BK-06). Нет такой → 404. */
    public VenueResponse findBySlug(String slug) {
        return venueRepository.findBySlug(slug)
                .map(VenueResponse::from)
                .orElseThrow(() -> new NotFoundException("Точка не найдена"));
    }

    @Transactional
    public VenueResponse create(VenueRequest request) {
        // Проверяем заранее ради понятного текста ошибки; от гонки двух запросов защищает UNIQUE в БД (→ тоже 409)
        if (venueRepository.existsBySlug(request.slug())) {
            throw slugTaken(request.slug());
        }
        Venue venue = new Venue();
        apply(request, venue);
        return VenueResponse.from(venueRepository.save(venue));
    }

    @Transactional
    public VenueResponse update(Long id, VenueRequest request) {
        Venue venue = getVenue(id);
        if (!venue.getSlug().equals(request.slug()) && venueRepository.existsBySlug(request.slug())) {
            throw slugTaken(request.slug());
        }
        apply(request, venue);
        // save() не нужен: entity из транзакции отслеживается, Hibernate сам сделает UPDATE при коммите
        return VenueResponse.from(venue);
    }

    private Venue getVenue(Long id) {
        return venueRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Точка с id " + id + " не найдена"));
    }

    private static ConflictException slugTaken(String slug) {
        return new ConflictException("Точка со slug «" + slug + "» уже есть");
    }

    private static void apply(VenueRequest request, Venue venue) {
        venue.setSlug(request.slug());
        venue.setNameKg(request.name().kg());
        venue.setNameRu(request.name().ru());
        venue.setDescriptionKg(request.description() == null ? null : request.description().kg());
        venue.setDescriptionRu(request.description() == null ? null : request.description().ru());
        venue.setLogoUrl(request.logoUrl());
        venue.setCoverUrl(request.coverUrl());
        venue.setPaused(request.isPaused());
        venue.setSortOrder(request.sortOrder());
    }
}
