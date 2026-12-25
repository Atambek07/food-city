package kg.foodcity.core.dish;

import static kg.foodcity.core.setting.SettingKey.WORKDAY_START;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import kg.foodcity.core.menu.MenuCache;
import kg.foodcity.core.modifier.ModifierOptionRepository;
import kg.foodcity.core.setting.SettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Сброс стоп-листа в начале рабочего дня (ТЗ: рабочий день 05:00–05:00, Asia/Bishkek): все блюда и варианты
 * модификаторов снова доступны. Начало дня — настройка {@code workday.start}, в коде час не пишем.
 * <p>
 * Как не сбросить дважды и не пропустить сброс (решение Атамбека по BK-07): в таблице {@code setting} под ключом
 * {@value #LAST_RESET_KEY} лежит дата рабочего дня, за который сброс уже был. Планировщик зовёт
 * {@link #resetStopList()} раз в минуту; сброс идёт, только если наступил рабочий день новее записанного. Сервис
 * лежал в 05:00 — сброс пройдёт при первом запуске после старта, один раз, даже если пропущено несколько дней.
 */
@Service
public class StopListService {

    /** Ключ строки в {@code setting} (миграция V7). Это не настройка из {@code SettingKey}: её пишет сервис. */
    static final String LAST_RESET_KEY = "workday.last_reset";

    private static final Logger log = LoggerFactory.getLogger(StopListService.class);

    private final DishRepository dishRepository;
    private final ModifierOptionRepository optionRepository;
    private final SettingService settings;
    private final JdbcTemplate jdbc;
    private final MenuCache menuCache;
    private final Clock clock;

    public StopListService(DishRepository dishRepository, ModifierOptionRepository optionRepository,
            SettingService settings, JdbcTemplate jdbc, MenuCache menuCache, Clock clock) {
        this.dishRepository = dishRepository;
        this.optionRepository = optionRepository;
        this.settings = settings;
        this.jdbc = jdbc;
        this.menuCache = menuCache;
        this.clock = clock;
    }

    /**
     * Сбросить стоп-лист, если за текущий рабочий день сброса ещё не было. Всё в одной транзакции: дата сброса
     * записывается вместе с самим сбросом — или ничего. Кэш меню всех точек сбрасывается после коммита.
     *
     * @return {@code true} — стоп-лист сброшен сейчас; {@code false} — за этот рабочий день уже сброшен
     */
    @Transactional
    public boolean resetStopList() {
        String workday = workdayOf(LocalDateTime.now(clock), settings.getTime(WORKDAY_START)).toString();
        // «занять» рабочий день: UPDATE пройдёт, только если там другая дата. Второй вызов в тот же день (или
        // второй экземпляр сервиса, который ждёт блокировку строки) обновит 0 строк и ничего не сбросит.
        int claimed = jdbc.update("UPDATE setting SET value = ? WHERE key = ? AND value <> ?",
                workday, LAST_RESET_KEY, workday);
        if (claimed == 0) {
            requireLastResetRow();
            return false;
        }
        int dishes = dishRepository.resetStopList();
        int options = optionRepository.resetStopList();
        menuCache.evictAllAfterCommit();
        log.info("Стоп-лист сброшен за рабочий день {}: блюд {}, вариантов {}", workday, dishes, options);
        return true;
    }

    /**
     * Рабочий день, которому принадлежит момент {@code now} (время Бишкека): до начала дня — ещё вчерашний.
     * Например, при начале 05:00: 25 декабря 04:59 → 24 декабря, 25 декабря 05:00 → 25 декабря.
     */
    static LocalDate workdayOf(LocalDateTime now, LocalTime workdayStart) {
        return now.toLocalTime().isBefore(workdayStart) ? now.toLocalDate().minusDays(1) : now.toLocalDate();
    }

    /** Нет строки — ошибка данных (как у SettingService): молча никогда не сбрасывать стоп-лист нельзя. */
    private void requireLastResetRow() {
        Integer rows = jdbc.queryForObject("SELECT count(*) FROM setting WHERE key = ?", Integer.class,
                LAST_RESET_KEY);
        if (rows == null || rows == 0) {
            throw new IllegalStateException("Нет строки " + LAST_RESET_KEY + " в таблице setting (миграция V7)");
        }
    }
}
