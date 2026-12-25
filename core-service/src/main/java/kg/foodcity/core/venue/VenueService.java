package kg.foodcity.core.venue;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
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
 * <p>
 * В каждом ответе — часы работы и {@code isOpenNow} по ним на текущее время Бишкека (BK-08, {@link VenueSchedule}).
 */
@Service
@Transactional(readOnly = true)
public class VenueService {

    private final VenueRepository venueRepository;
    private final VenueHoursRepository hoursRepository;
    private final Clock clock;

    // Зависимость через конструктор: в unit-тесте подставляем mock без Spring
    public VenueService(VenueRepository venueRepository, VenueHoursRepository hoursRepository, Clock clock) {
        this.venueRepository = venueRepository;
        this.hoursRepository = hoursRepository;
        this.clock = clock;
    }

    /** Часы всех точек — одним запросом, не по запросу на точку. */
    public List<VenueResponse> findAll() {
        List<Venue> venues = venueRepository.findAllByOrderBySortOrderAscIdAsc();
        if (venues.isEmpty()) {
            return List.of();
        }
        Map<Long, List<VenueHours>> hoursByVenue = hoursRepository
                .findByVenueIdInOrderByVenueIdAscDayOfWeekAsc(venues.stream().map(Venue::getId).toList()).stream()
                .collect(Collectors.groupingBy(VenueHours::getVenueId));
        LocalDateTime now = LocalDateTime.now(clock);
        return venues.stream()
                .map(venue -> toResponse(venue, hoursByVenue.getOrDefault(venue.getId(), List.of()), now))
                .toList();
    }

    public VenueResponse findById(Long id) {
        return toResponse(getVenue(id));
    }

    /** Точка по slug — для публичного меню {@code GET /api/venues/{slug}/menu} (BK-06). Нет такой → 404. */
    public VenueResponse findBySlug(String slug) {
        return venueRepository.findBySlug(slug)
                .map(this::toResponse)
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
        // у новой точки часов ещё нет — она закрыта, пока менеджер или админ не задаст часы (решение Атамбека)
        return toResponse(venueRepository.save(venue), List.of(), LocalDateTime.now(clock));
    }

    @Transactional
    public VenueResponse update(Long id, VenueRequest request) {
        Venue venue = getVenue(id);
        if (!venue.getSlug().equals(request.slug()) && venueRepository.existsBySlug(request.slug())) {
            throw slugTaken(request.slug());
        }
        apply(request, venue);
        // save() не нужен: entity из транзакции отслеживается, Hibernate сам сделает UPDATE при коммите
        return toResponse(venue);
    }

    /** Одна точка: её неделя — отдельным запросом. */
    private VenueResponse toResponse(Venue venue) {
        return toResponse(venue, hoursRepository.findByVenueIdOrderByDayOfWeekAsc(venue.getId()),
                LocalDateTime.now(clock));
    }

    /** {@code now} — время Бишкека (зона бина Clock); пауза или нет часов на сегодня → isOpenNow = false. */
    private static VenueResponse toResponse(Venue venue, List<VenueHours> week, LocalDateTime now) {
        return VenueResponse.from(venue, week, VenueSchedule.isOpenAt(venue.isPaused(), week, now));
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
