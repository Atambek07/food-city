package kg.foodcity.core.table;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.TreeMap;
import kg.foodcity.core.booking.ReservationRepository;
import kg.foodcity.core.booking.ReservationStatus;
import kg.foodcity.core.booking.ZoneRepository;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.hall.dto.HallResponse;
import kg.foodcity.core.table.dto.LayoutRequest;
import kg.foodcity.core.table.dto.TablePublicResponse;
import kg.foodcity.core.table.dto.TableRequest;
import kg.foodcity.core.table.dto.TableResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Вся логика столов: CRUD для админа и поиск стола по QR-токену для гостя.
 * <p>
 * Правила: номер стола уникален внутри зала (в разных залах «1-07» может повторяться); qrToken выдаёт сервер
 * при создании и больше не меняет — QR уже напечатан и наклеен на стол.
 */
@Service
@Transactional(readOnly = true)
public class TableService {

    private static final String QR_NOT_FOUND = "Стол не найден: проверьте QR-код";

    private final Clock clock;
    private final DiningTableRepository tableRepository;
    private final HallRepository hallRepository;
    private final QrTokenGenerator tokenGenerator;
    private final ZoneRepository zoneRepository;
    private final ReservationRepository reservationRepository;

    // Зависимости через конструктор: в unit-тесте подставляем mock-и без Spring
    public TableService(DiningTableRepository tableRepository, HallRepository hallRepository,
            QrTokenGenerator tokenGenerator, ZoneRepository zoneRepository,
            ReservationRepository reservationRepository, Clock clock) {
        this.clock = clock;
        this.tableRepository = tableRepository;
        this.hallRepository = hallRepository;
        this.tokenGenerator = tokenGenerator;
        this.zoneRepository = zoneRepository;
        this.reservationRepository = reservationRepository;
    }

    /** {@code hallId == null} — все столы, иначе столы одного зала (несуществующий зал → пустой список). */
    public List<TableResponse> findAll(Long hallId) {
        List<DiningTable> tables = hallId == null
                ? tableRepository.findAllByOrderByHallIdAscNumberAsc()
                : tableRepository.findAllByHallIdOrderByNumberAsc(hallId);
        return tables.stream().map(TableResponse::from).toList();
    }

    public TableResponse findById(Long id) {
        return TableResponse.from(getTable(id));
    }

    /** Гость отсканировал QR: стол и его зал. Токен в текст ошибки не пишем — это секрет. */
    public TablePublicResponse findByQrToken(String qrToken) {
        DiningTable table = tableRepository.findByQrToken(qrToken)
                .orElseThrow(() -> new NotFoundException(QR_NOT_FOUND));
        // Выключенный стол гость открыть не может. Ответ тот же, что у несуществующего токена:
        // по нему нельзя понять, что такой стол есть
        if (!table.isActive()) {
            throw new NotFoundException(QR_NOT_FOUND);
        }
        // Зал есть всегда: hall_id NOT NULL и внешний ключ на hall
        HallResponse hall = hallRepository.findById(table.getHallId())
                .map(HallResponse::from)
                .orElseThrow();
        return TablePublicResponse.from(table, hall);
    }

    /**
     * Официант вводит номер стола: ищем только в его зале (claim {@code hallId}) и только включённый стол.
     * Чужой зал, выключенный или несуществующий стол — один и тот же 404.
     */
    public TableResponse findForWaiter(Long hallId, String number) {
        return tableRepository.findByHallIdAndNumber(hallId, number.strip())
                .filter(DiningTable::isActive)
                .map(TableResponse::from)
                .orElseThrow(() -> new NotFoundException("Стол " + number.strip() + " в вашем зале не найден"));
    }

    @Transactional
    public List<TableResponse> saveLayout(Long hallId, LayoutRequest request) {
        requireHall(hallId);
        var existing = new TreeMap<Long, LayoutRequest.Item>();
        for (var item : request.tables()) {
            if (!hallId.equals(item.table().hallId())) {
                throw new BadRequestException("Все столы должны принадлежать выбранному залу");
            }
            if (item.id() == null) {
                if (item.version() != null || Boolean.FALSE.equals(item.table().active())) {
                    throw new BadRequestException("Новый стол должен быть активным и без версии");
                }
            } else if (item.version() == null || existing.put(item.id(), item) != null) {
                throw new BadRequestException("Укажите каждый стол один раз с его версией");
            }
        }
        // Единый порядок блокировок для редакторов. Создание брони берёт ту же блокировку стола.
        for (var item : existing.values()) {
            var table = tableRepository.findLockedById(item.id())
                    .filter(t -> hallId.equals(t.getHallId()) && t.isActive() && t.getVersion() == item.version())
                    .orElseThrow(() -> new ConflictException("Планировка изменилась. Обновите страницу и повторите правки"));
            if (Boolean.FALSE.equals(item.table().active())) {
                requireFree(table);
                table.setActive(false);
            } else {
                update(item.id(), item.table());
            }
        }
        for (var item : request.tables()) {
            if (item.id() == null) create(item.table());
        }
        tableRepository.flush();
        return findAll(hallId);
    }

    private void requireFree(DiningTable table) {
        reservationRepository.nextBooking(table.getId(), table.getZoneId(), OffsetDateTime.now(clock),
                ReservationStatus.ACTIVE).ifPresent(start -> {
                    var local = start.atZoneSameInstant(clock.getZone());
                    throw new ConflictException("У стола " + table.getNumber() + " есть брони на "
                            + local.format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")));
                });
    }

    @Transactional
    public TableResponse create(TableRequest request) {
        requireHall(request.hallId());
        requireZone(request);
        if (zoneBooked(request.zoneId())) {
            throw new ConflictException("У зоны есть активные брони: состав зоны сейчас менять нельзя");
        }
        // Проверяем заранее ради понятного текста; от гонки двух запросов защищает UNIQUE в БД (→ тоже 409)
        if (tableRepository.existsByHallIdAndNumber(request.hallId(), request.number())) {
            throw numberTaken(request.number());
        }
        DiningTable table = new DiningTable();
        apply(request, table);
        table.setQrToken(tokenGenerator.generate());
        return TableResponse.from(tableRepository.save(table));
    }

    @Transactional
    public TableResponse update(Long id, TableRequest request) {
        DiningTable table = getTable(id);
        requireHall(request.hallId());
        requireZone(request);
        if (table.isActive() && Boolean.FALSE.equals(request.active())) requireFree(table);
        // зал и зона — часть брони (hall_id брони, правило «зона против её столов»): с активными бронями не меняем
        boolean moved = !table.getHallId().equals(request.hallId())
                || !java.util.Objects.equals(table.getZoneId(), request.zoneId());
        if (moved && reservationRepository.existsByTableIdAndStatusIn(id,
                ReservationStatus.ACTIVE)) {
            throw new ConflictException("У стола есть активные брони: зал и зону сейчас менять нельзя");
        }
        // перенос в зону / из зоны меняет и её «свободна ли»: старая и новая зона не должны иметь активных броней (L10)
        if (!java.util.Objects.equals(table.getZoneId(), request.zoneId())
                && (zoneBooked(table.getZoneId()) || zoneBooked(request.zoneId()))) {
            throw new ConflictException("У зоны есть активные брони: состав зоны сейчас менять нельзя");
        }
        if (tableRepository.existsByHallIdAndNumberAndIdNot(request.hallId(), request.number(), id)) {
            throw numberTaken(request.number());
        }
        apply(request, table);
        tableRepository.flush();
        return TableResponse.from(table);
    }

    @Transactional
    public void delete(Long id) {
        DiningTable table = getTable(id);
        // История броней ссылается на стол: такой стол не удаляют, а выключают
        if (reservationRepository.existsByTableId(id)) {
            throw new ConflictException("У стола есть брони: выключите его (active = false) вместо удаления");
        }
        tableRepository.delete(table);
    }

    private DiningTable getTable(Long id) {
        return tableRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Стол с id " + id + " не найден"));
    }

    /** Зал из тела запроса не найден — ошибка в данных запроса (400), а не «нет такого стола» (404). */
    private void requireHall(Long hallId) {
        if (!hallRepository.existsById(hallId)) {
            throw new BadRequestException("Зал с id " + hallId + " не найден");
        }
    }

    private boolean zoneBooked(Long zoneId) {
        return zoneId != null && reservationRepository.existsByZoneIdAndStatusIn(zoneId,
                ReservationStatus.ACTIVE);
    }

    /** Зона из запроса есть и стоит в том же зале, что и стол. */
    private void requireZone(TableRequest request) {
        if (request.zoneId() == null) {
            return;
        }
        boolean sameHall = zoneRepository.findById(request.zoneId())
                .map(zone -> zone.getHallId().equals(request.hallId()))
                .orElseThrow(() -> new BadRequestException("Зона с id " + request.zoneId() + " не найдена"));
        if (!sameHall) {
            throw new BadRequestException("Зона стола должна быть в том же зале");
        }
    }

    private static ConflictException numberTaken(String number) {
        return new ConflictException("Стол с номером «" + number + "» уже есть в этом зале");
    }

    private static void apply(TableRequest request, DiningTable table) {
        table.setHallId(request.hallId());
        table.setNumber(request.number());
        table.setCapacity(request.capacity());
        table.setBookable(request.bookable());
        table.setZoneId(request.zoneId());
        // Поле не пришло → стол в работе (default true из контракта)
        table.setActive(request.active() == null || request.active());
        table.setSeatType(request.seatType());
        table.setShape(request.shape());
        table.setPosX(request.x());
        table.setPosY(request.y());
        table.setRotation(request.rotation() == null ? 0 : request.rotation());
        table.setWidth(request.width());
        table.setHeight(request.height());
        table.setDemo(Boolean.TRUE.equals(request.demo()));
    }
}
