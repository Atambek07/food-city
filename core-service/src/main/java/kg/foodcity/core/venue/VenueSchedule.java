package kg.foodcity.core.venue;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Правило «открыта ли точка» (ТЗ §6.1, §9; BK-08) — без Spring и БД, чтобы проверять его простыми unit-тестами.
 * Решения Атамбека по BK-08:
 * <ul>
 *   <li>точка на паузе ({@code isPaused}) закрыта всегда, какие бы ни были часы;</li>
 *   <li>смотрим только строку текущего дня недели; дня нет в расписании — в этот день закрыта;</li>
 *   <li>открытие входит, закрытие нет: Tez Tez 10:00–24:00 открыта в 10:00 и в 23:59, закрыта в 09:59 и в 00:00;</li>
 *   <li>время сравниваем в минутах от начала суток, «24:00» = 1440 (в LocalTime 24:00 нет). Поэтому 24/7 во вторник
 *       в 00:00 открыта по строке вторника 00:00–24:00, а «24:00» понедельника во вторник не переходит.</li>
 * </ul>
 * Время суток — уже по Бишкеку: переводит {@link VenueHoursService} и {@link VenueService}.
 */
public final class VenueSchedule {

    /** «До полуночи»: конец дня, такого времени в LocalTime нет. */
    public static final String MIDNIGHT = "24:00";

    private static final int MINUTES_PER_DAY = 24 * 60;

    private VenueSchedule() {
    }

    /** Открыта ли точка в момент {@code localNow} (дата и время по Бишкеку) по часам недели {@code week}. */
    public static boolean isOpenAt(boolean paused, List<VenueHours> week, LocalDateTime localNow) {
        if (paused) {
            return false;
        }
        int today = localNow.getDayOfWeek().getValue();
        // секунды отбрасываем: границы — целые минуты, 09:59:59 ещё до 10:00
        int now = localNow.getHour() * 60 + localNow.getMinute();
        return week.stream()
                .filter(day -> day.getDayOfWeek() == today)
                .anyMatch(day -> minutes(day.getOpenTime()) <= now && now < minutes(day.getCloseTime()));
    }

    /** «HH:mm» → минуты от начала суток; «24:00» → 1440. Строку уже проверил DTO запроса или вернула БД. */
    public static int minutes(String time) {
        if (MIDNIGHT.equals(time)) {
            return MINUTES_PER_DAY;
        }
        return Integer.parseInt(time.substring(0, 2)) * 60 + Integer.parseInt(time.substring(3, 5));
    }
}
