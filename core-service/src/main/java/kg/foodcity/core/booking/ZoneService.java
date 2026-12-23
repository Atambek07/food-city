package kg.foodcity.core.booking;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import kg.foodcity.core.booking.dto.ZoneRequest;
import kg.foodcity.core.booking.dto.ZoneResponse;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.table.DiningTable;
import kg.foodcity.core.table.DiningTableRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** CRUD зон для админа ({@code /api/admin/zones}). Столы в зону включает админ через {@code zoneId} стола. */
@Service
@Transactional(readOnly = true)
public class ZoneService {

    private final ZoneRepository zoneRepository;
    private final HallRepository hallRepository;
    private final DiningTableRepository tableRepository;
    private final ReservationRepository reservationRepository;

    public ZoneService(ZoneRepository zoneRepository, HallRepository hallRepository,
            DiningTableRepository tableRepository, ReservationRepository reservationRepository) {
        this.zoneRepository = zoneRepository;
        this.hallRepository = hallRepository;
        this.tableRepository = tableRepository;
        this.reservationRepository = reservationRepository;
    }

    public List<ZoneResponse> findAll() {
        return toResponses(zoneRepository.findAllByOrderByHallIdAscIdAsc());
    }

    public ZoneResponse findById(Long id) {
        return toResponses(List.of(getZone(id))).getFirst();
    }

    @Transactional
    public ZoneResponse create(ZoneRequest request) {
        Zone zone = new Zone();
        apply(request, zone);
        return toResponses(List.of(zoneRepository.save(zone))).getFirst();
    }

    @Transactional
    public ZoneResponse update(Long id, ZoneRequest request) {
        Zone zone = getZone(id);
        if (!zone.getHallId().equals(request.hallId())) {
            if (tableRepository.existsByZoneId(id)) {
                throw new ConflictException("В зоне есть столы другого зала: сначала уберите их из зоны");
            }
            if (reservationRepository.existsByZoneIdAndStatusIn(id, ReservationStatus.ACTIVE)) {
                throw new ConflictException("У зоны есть активные брони: зал сейчас менять нельзя");
            }
        }
        apply(request, zone);
        return toResponses(List.of(zone)).getFirst();
    }

    @Transactional
    public void delete(Long id) {
        Zone zone = getZone(id);
        if (tableRepository.existsByZoneId(id)) {
            throw new ConflictException("В зоне есть столы: сначала уберите их из зоны");
        }
        // История броней ссылается на зону (FK): такую зону не удаляем
        if (reservationRepository.existsByZoneId(id)) {
            throw new ConflictException("У зоны есть брони, удалить её нельзя");
        }
        zoneRepository.delete(zone);
    }

    /** Зоны с id своих столов: столы всех зон одним запросом. */
    List<ZoneResponse> toResponses(List<Zone> zones) {
        Map<Long, List<Long>> tableIds = tableRepository
                .findAllByZoneIdIn(zones.stream().map(Zone::getId).toList()).stream()
                .collect(Collectors.groupingBy(DiningTable::getZoneId,
                        Collectors.mapping(DiningTable::getId, Collectors.toList())));
        return zones.stream()
                .map(z -> ZoneResponse.from(z, tableIds.getOrDefault(z.getId(), List.of())))
                .toList();
    }

    private Zone getZone(Long id) {
        return zoneRepository.findById(id).orElseThrow(() -> new NotFoundException("Зона с id " + id + " не найдена"));
    }

    private void apply(ZoneRequest request, Zone zone) {
        if (!hallRepository.existsById(request.hallId())) {
            throw new BadRequestException("Зал с id " + request.hallId() + " не найден");
        }
        zone.setHallId(request.hallId());
        zone.setNameKg(request.name().kg());
        zone.setNameRu(request.name().ru());
        zone.setCapacity(request.capacity());
    }
}
