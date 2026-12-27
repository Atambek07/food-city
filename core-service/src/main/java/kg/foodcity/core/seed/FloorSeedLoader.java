package kg.foodcity.core.seed;

import java.math.BigDecimal;
import java.util.List;
import kg.foodcity.core.hall.Hall;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.table.DiningTable;
import kg.foodcity.core.table.DiningTableRepository;
import kg.foodcity.core.table.QrTokenGenerator;
import kg.foodcity.core.table.SeatType;
import kg.foodcity.core.table.TableShape;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * DEMO-этажи и столы для проверки интерфейсов (ТЗ v1.0 §1.1, §6.8; master prompt «пометь их как DEMO»). Только профиль
 * {@code demo-seed} и только в пустой базе (нет ни одного зала): реальную планировку, заведённую админом, не трогает.
 * <p>
 * 2 этаж — типы и количество со слов владельца 22.12 («примерно»: 78 столов, ~282 места, research/floor2_tables.md),
 * расстановка выдумана сеткой. 1 и 3 этажи — данных нет ⚠: по 12 условных столов. Все столы {@code is_demo = true},
 * координаты — условная сетка плана 0–1000; настоящую планировку админ задаст в редакторе (R9).
 */
@Component
@Profile("demo-seed")
public class FloorSeedLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FloorSeedLoader.class);

    record Group(SeatType seatType, int count, int capacity) {
    }

    record Floor(short floor, String nameKg, String nameRu, List<Group> groups) {
    }

    static final List<Floor> FLOORS = List.of(
            new Floor((short) 1, "1-кабат", "1 этаж", List.of(
                    new Group(SeatType.SOFA_4, 8, 4), new Group(SeatType.CHAIRS_2, 4, 2))),
            new Floor((short) 2, "2-кабат", "2 этаж", List.of(
                    new Group(SeatType.SOFA_4, 45, 4), new Group(SeatType.CHAIRS_4, 10, 4),
                    new Group(SeatType.CHAIRS_2, 5, 2), new Group(SeatType.ROUND_SOFA_4, 8, 4),
                    new Group(SeatType.WALL_SOFA_2, 10, 2))),
            new Floor((short) 3, "3-кабат", "3 этаж", List.of(
                    new Group(SeatType.CHAIRS_4, 12, 4))));

    private static final int COLUMNS = 10;

    private final HallRepository halls;
    private final DiningTableRepository tables;
    private final QrTokenGenerator tokens;

    public FloorSeedLoader(HallRepository halls, DiningTableRepository tables, QrTokenGenerator tokens) {
        this.halls = halls;
        this.tables = tables;
        this.tokens = tokens;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (halls.count() > 0) {
            log.info("DEMO-этажи: залы уже есть в базе — пропускаю");
            return;
        }
        for (Floor floor : FLOORS) {
            Hall hall = new Hall();
            hall.setNameKg(floor.nameKg());
            hall.setNameRu(floor.nameRu());
            hall.setFloor(floor.floor());
            hall.setBookable(true);
            halls.save(hall);
            int n = 0;
            for (Group group : floor.groups()) {
                for (int i = 0; i < group.count(); i++) {
                    tables.save(table(hall.getId(), floor.floor(), n++, group));
                }
            }
            log.info("DEMO-этажи: {} — {} столов", floor.nameRu(), n);
        }
    }

    private DiningTable table(Long hallId, short floor, int index, Group group) {
        boolean round = group.seatType() == SeatType.ROUND_SOFA_4;
        DiningTable t = new DiningTable();
        t.setHallId(hallId);
        t.setNumber("%d-%02d".formatted(floor, index + 1));
        t.setCapacity(group.capacity());
        t.setQrToken(tokens.generate());
        t.setBookable(true);
        t.setActive(true);
        t.setSeatType(group.seatType());
        t.setShape(round ? TableShape.ROUND : TableShape.RECT);
        // условная сетка: 10 столов в ряд, шаг 90 единиц плана
        t.setPosX(BigDecimal.valueOf(60 + (index % COLUMNS) * 90L));
        t.setPosY(BigDecimal.valueOf(60 + (index / COLUMNS) * 90L));
        t.setWidth(BigDecimal.valueOf(round ? 50 : 60));
        t.setHeight(BigDecimal.valueOf(round ? 50 : 40));
        t.setDemo(true);
        return t;
    }
}
