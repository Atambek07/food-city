package kg.foodcity.core.venue;

import java.time.Clock;
import java.time.OffsetDateTime;
import kg.foodcity.core.common.error.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Часы работы точек (BK-08). Здесь же {@link #isOpenAt} — одна строка для других модулей: расчёт заказа проверяет,
 * открыта ли точка (пицца в доставке — только в часы Tez Tez), предзаказ — со временем {@code scheduled_at}.
 */
@Service
@Transactional(readOnly = true)
public class VenueHoursService {

    private final VenueHoursRepository hoursRepository;
    private final VenueRepository venueRepository;
    private final Clock clock;

    public VenueHoursService(VenueHoursRepository hoursRepository, VenueRepository venueRepository, Clock clock) {
        this.hoursRepository = hoursRepository;
        this.venueRepository = venueRepository;
        this.clock = clock;
    }

    /**
     * Открыта ли точка в момент {@code moment}. Момент может прийти в любом смещении (из JSON заказа): переводим его
     * во время Бишкека (зона бина {@link Clock}). Нет такой точки → 404, на паузе или дня нет в расписании → false.
     */
    public boolean isOpenAt(Long venueId, OffsetDateTime moment) {
        Venue venue = venueRepository.findById(venueId)
                .orElseThrow(() -> new NotFoundException("Точка с id " + venueId + " не найдена"));
        return VenueSchedule.isOpenAt(venue.isPaused(), hoursRepository.findByVenueIdOrderByDayOfWeekAsc(venueId),
                moment.atZoneSameInstant(clock.getZone()).toLocalDateTime());
    }
}
