package kg.foodcity.core.venue;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import kg.foodcity.core.common.db.DbLock;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.security.OwnershipGuard;
import kg.foodcity.core.venue.dto.VenueHoursRequest;
import kg.foodcity.core.venue.dto.VenueHoursResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Часы работы точек (BK-08): запись недели менеджером и админом и {@link #isOpenAt} — одна строка для других
 * модулей: расчёт заказа проверяет, открыта ли точка (пицца в доставке — только в часы Tez Tez), предзаказ — со
 * временем {@code scheduled_at}.
 */
@Service
@Transactional(readOnly = true)
public class VenueHoursService {

    private final VenueHoursRepository hoursRepository;
    private final VenueRepository venueRepository;
    private final OwnershipGuard ownershipGuard;
    private final DbLock dbLock;
    private final Clock clock;

    public VenueHoursService(VenueHoursRepository hoursRepository, VenueRepository venueRepository,
            OwnershipGuard ownershipGuard, DbLock dbLock, Clock clock) {
        this.hoursRepository = hoursRepository;
        this.venueRepository = venueRepository;
        this.ownershipGuard = ownershipGuard;
        this.dbLock = dbLock;
        this.clock = clock;
    }

    /**
     * Открыта ли точка в момент {@code moment}. Момент может прийти в любом смещении (из JSON заказа): переводим его
     * во время Бишкека (зона бина {@link Clock}). Нет такой точки → 404, на паузе или дня нет в расписании → false.
     */
    public boolean isOpenAt(Long venueId, OffsetDateTime moment) {
        Venue venue = getVenue(venueId);
        return VenueSchedule.isOpenAt(venue.isPaused(), hoursRepository.findByVenueIdOrderByDayOfWeekAsc(venueId),
                moment.atZoneSameInstant(clock.getZone()).toLocalDateTime());
    }

    /** Менеджер: новая неделя своей точки. Нет точки → 404, чужая точка → 403. */
    @Transactional
    public List<VenueHoursResponse> replaceOwn(Long venueId, List<VenueHoursRequest> week) {
        getVenue(venueId);
        ownershipGuard.checkVenue(venueId);
        return write(venueId, week);
    }

    /** Админ: новая неделя любой точки (по ТЗ админ управляет точками; иначе новую точку без менеджера не открыть). */
    @Transactional
    public List<VenueHoursResponse> replace(Long venueId, List<VenueHoursRequest> week) {
        getVenue(venueId);
        return write(venueId, week);
    }

    /**
     * Полная замена: старую неделю удаляем, новую вставляем, ответ — по порядку дней. Пустой массив — точка закрыта
     * всю неделю. Формат, повторы дней и порядок времени уже проверил Bean Validation в контроллере.
     */
    private List<VenueHoursResponse> write(Long venueId, List<VenueHoursRequest> week) {
        // два PUT одной точки сразу (менеджер и админ) идут по очереди: иначе второй вставит свою неделю поверх ещё
        // не удалённой первой и упрётся в UNIQUE (venue_id, day_of_week)
        dbLock.lock("venue-hours:" + venueId);
        hoursRepository.deleteByVenueId(venueId);
        List<VenueHours> saved = hoursRepository.saveAll(week.stream().map(day -> toEntity(venueId, day)).toList());
        return saved.stream()
                .sorted(Comparator.comparing(VenueHours::getDayOfWeek))
                .map(VenueHoursResponse::from)
                .toList();
    }

    private Venue getVenue(Long venueId) {
        return venueRepository.findById(venueId)
                .orElseThrow(() -> new NotFoundException("Точка с id " + venueId + " не найдена"));
    }

    private static VenueHours toEntity(Long venueId, VenueHoursRequest day) {
        VenueHours hours = new VenueHours();
        hours.setVenueId(venueId);
        hours.setDayOfWeek(day.dayOfWeek().shortValue());
        hours.setOpenTime(day.openTime());
        hours.setCloseTime(day.closeTime());
        return hours;
    }
}
