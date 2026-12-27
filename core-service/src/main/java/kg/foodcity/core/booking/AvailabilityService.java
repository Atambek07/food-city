package kg.foodcity.core.booking;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import kg.foodcity.core.booking.BookingRules.Period;
import kg.foodcity.core.booking.dto.AvailabilityResponse;
import kg.foodcity.core.booking.dto.AvailabilityResponse.FreeTable;
import kg.foodcity.core.booking.dto.ZoneResponse;
import kg.foodcity.core.hall.Hall;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.table.DiningTable;
import kg.foodcity.core.table.DiningTableRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Подбор свободных столов и зон ({@code GET /api/booking/availability}, ТЗ §6.6). Только подсказка: окончательно
 * пересечение запрещает EXCLUDE в БД (ADR 0004). Стол зоны свободен, если свободна и его зона; зона свободна,
 * если свободны все её столы (decisions №25).
 */
@Service
@Transactional(readOnly = true)
public class AvailabilityService {

    private final BookingRules rules;
    private final HallRepository hallRepository;
    private final DiningTableRepository tableRepository;
    private final ZoneRepository zoneRepository;
    private final ReservationRepository reservationRepository;
    private final ZoneService zoneService;
    private final Clock clock;

    public AvailabilityService(BookingRules rules, HallRepository hallRepository,
            DiningTableRepository tableRepository, ZoneRepository zoneRepository,
            ReservationRepository reservationRepository, ZoneService zoneService, Clock clock) {
        this.rules = rules;
        this.hallRepository = hallRepository;
        this.tableRepository = tableRepository;
        this.zoneRepository = zoneRepository;
        this.reservationRepository = reservationRepository;
        this.zoneService = zoneService;
        this.clock = clock;
    }

    public AvailabilityResponse find(LocalDate date, LocalTime time, Integer durationHours, int guests) {
        Period period = rules.period(date, time, durationHours);
        Set<Long> bookableHalls = hallRepository.findAll().stream()
                .filter(Hall::isBookable).map(Hall::getId).collect(Collectors.toSet());
        Set<Long> busyTables = new HashSet<>(reservationRepository.busyTableIds(period.start(), period.busyUntil(),
                ReservationStatus.ACTIVE));
        Set<Long> busyZones = new HashSet<>(reservationRepository.busyZoneIds(period.start(), period.busyUntil(),
                ReservationStatus.ACTIVE));
        List<DiningTable> allTables = tableRepository.findAll();
        // зона занята и тогда, когда забронирован хоть один её стол
        allTables.stream()
                .filter(t -> t.getZoneId() != null && busyTables.contains(t.getId()))
                .forEach(t -> busyZones.add(t.getZoneId()));

        List<FreeTable> tables = allTables.stream()
                .filter(t -> t.isActive() && t.isBookable() && bookableHalls.contains(t.getHallId()))
                .filter(t -> t.getCapacity() >= guests)
                .filter(t -> !busyTables.contains(t.getId()))
                .filter(t -> t.getZoneId() == null || !busyZones.contains(t.getZoneId()))
                .sorted(java.util.Comparator.comparing(DiningTable::getHallId).thenComparing(DiningTable::getNumber))
                .map(FreeTable::from)
                .toList();
        List<ZoneResponse> zones = zoneService.toResponses(zoneRepository.findAllByOrderByHallIdAscIdAsc().stream()
                .filter(z -> bookableHalls.contains(z.getHallId()))
                .filter(z -> z.getCapacity() >= guests)
                .filter(z -> !busyZones.contains(z.getId()))
                .toList());
        return new AvailabilityResponse(period.start().atZoneSameInstant(clock.getZone()).toOffsetDateTime(),
                period.end().atZoneSameInstant(clock.getZone()).toOffsetDateTime(), tables, zones);
    }
}
