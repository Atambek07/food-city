package kg.foodcity.core.hall;

import java.util.List;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.booking.ZoneRepository;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.hall.dto.HallRequest;
import kg.foodcity.core.hall.dto.HallResponse;
import kg.foodcity.core.table.DiningTableRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Вся логика залов. Контроллер только передаёт сюда DTO, репозиторий только читает и пишет таблицу.
 * <p>
 * Зал, на который что-то ссылается (столы, официанты), не удаляем: проверяем это заранее и отвечаем 409
 * с понятным текстом, а не ловим ошибку внешнего ключа от БД. Брони держатся за столы и зоны зала, поэтому
 * отдельной проверки броней не нужно.
 */
@Service
@Transactional(readOnly = true)
public class HallService {

    private final HallRepository hallRepository;
    private final DiningTableRepository tableRepository;
    private final AppUserRepository userRepository;
    private final ZoneRepository zoneRepository;

    // Зависимости через конструктор: в unit-тесте подставляем mock-и без Spring
    public HallService(HallRepository hallRepository, DiningTableRepository tableRepository,
            AppUserRepository userRepository, ZoneRepository zoneRepository) {
        this.hallRepository = hallRepository;
        this.tableRepository = tableRepository;
        this.userRepository = userRepository;
        this.zoneRepository = zoneRepository;
    }

    public List<HallResponse> findAll() {
        return hallRepository.findAllByOrderByFloorAscIdAsc().stream()
                .map(HallResponse::from)
                .toList();
    }

    public HallResponse findById(Long id) {
        return HallResponse.from(getHall(id));
    }

    @Transactional
    public HallResponse create(HallRequest request) {
        Hall hall = new Hall();
        apply(request, hall);
        return HallResponse.from(hallRepository.save(hall));
    }

    @Transactional
    public HallResponse update(Long id, HallRequest request) {
        Hall hall = getHall(id);
        apply(request, hall);
        // save() не нужен: entity из транзакции отслеживается, Hibernate сам сделает UPDATE при коммите
        return HallResponse.from(hall);
    }

    @Transactional
    public void delete(Long id) {
        Hall hall = getHall(id);
        if (tableRepository.existsByHallId(id)) {
            throw new ConflictException("В зале есть столы, сначала удалите их или перенесите в другой зал");
        }
        if (zoneRepository.existsByHallId(id)) {
            throw new ConflictException("В зале есть зоны, сначала удалите их");
        }
        if (userRepository.existsByHallId(id)) {
            throw new ConflictException("К залу привязаны официанты, сначала переведите их в другой зал");
        }
        hallRepository.delete(hall);
    }

    private Hall getHall(Long id) {
        return hallRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Зал с id " + id + " не найден"));
    }

    private static void apply(HallRequest request, Hall hall) {
        hall.setNameKg(request.name().kg());
        hall.setNameRu(request.name().ru());
        hall.setFloor(request.floor());
        hall.setBookable(request.bookable());
    }
}
