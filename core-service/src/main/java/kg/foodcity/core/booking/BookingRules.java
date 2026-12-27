package kg.foodcity.core.booking;

import static kg.foodcity.core.setting.SettingKey.BOOKING_DEPOSIT_MIN_GUESTS;
import static kg.foodcity.core.setting.SettingKey.BOOKING_DEPOSIT_PER_GUEST;
import static kg.foodcity.core.setting.SettingKey.BOOKING_DURATION_DEFAULT;
import static kg.foodcity.core.setting.SettingKey.BOOKING_DURATION_MAX;
import static kg.foodcity.core.setting.SettingKey.BOOKING_DURATION_MIN;
import static kg.foodcity.core.setting.SettingKey.BOOKING_MAX_ADVANCE;
import static kg.foodcity.core.setting.SettingKey.BOOKING_MIN_ADVANCE;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.setting.SettingService;
import org.springframework.stereotype.Component;

/**
 * Правила брони из настроек (ТЗ §6.6, docs/settings.md, все значения ⚠): интервал «не раньше чем за … и не позже
 * чем за …», длительность, нужен ли депозит и какой. Чисел в коде нет — только ключи.
 */
@Component
public class BookingRules {

    private final SettingService settings;
    private final Clock clock;

    public BookingRules(SettingService settings, Clock clock) {
        this.settings = settings;
        this.clock = clock;
    }

    /** Полуоткрытый интервал брони {@code [start, end)}. */
    public record Period(OffsetDateTime start, OffsetDateTime end, int bufferMinutes) {
        public OffsetDateTime busyUntil() { return end.plusMinutes(bufferMinutes); }
    }

    /** Дата и время в зоне Asia/Bishkek + длительность в часах (null — по умолчанию) → проверенный интервал. */
    public Period period(LocalDate date, LocalTime time, Integer durationHours) {
        if (time.getSecond() != 0 || time.getNano() != 0) {
            throw new BadRequestException("Время брони — с точностью до минуты, например 19:00");
        }
        Duration duration = durationHours == null
                ? settings.getDuration(BOOKING_DURATION_DEFAULT)
                : Duration.ofHours(durationHours);
        Duration min = settings.getDuration(BOOKING_DURATION_MIN);
        Duration max = settings.getDuration(BOOKING_DURATION_MAX);
        if (duration.compareTo(min) < 0 || duration.compareTo(max) > 0) {
            throw new BadRequestException("Длительность брони — от " + human(min) + " до " + human(max));
        }
        OffsetDateTime start = ZonedDateTime.of(date, time, clock.getZone()).toOffsetDateTime();
        OffsetDateTime now = OffsetDateTime.now(clock);
        Duration minAdvance = settings.getDuration(BOOKING_MIN_ADVANCE);
        if (start.isBefore(now.plus(minAdvance))) {
            throw new BadRequestException("Бронь — не раньше чем за " + human(minAdvance) + " до прихода");
        }
        Duration maxAdvance = settings.getDuration(BOOKING_MAX_ADVANCE);
        if (start.isAfter(now.plus(maxAdvance))) {
            throw new BadRequestException("Бронь — не дальше чем на " + human(maxAdvance) + " вперёд");
        }
        int buffer = settings.getInt(kg.foodcity.core.setting.SettingKey.BOOKING_BUFFER);
        if (buffer < 0) throw new IllegalStateException("booking.buffer не может быть отрицательным");
        return new Period(start, start.plus(duration), buffer);
    }

    /** Сумма депозита или null: нужен для зоны или от N гостей, N × ставка за гостя (ТЗ §6.6). */
    public BigDecimal deposit(boolean zone, int guests) {
        if (!zone && guests < settings.getInt(BOOKING_DEPOSIT_MIN_GUESTS)) {
            return null;
        }
        return settings.getMoney(BOOKING_DEPOSIT_PER_GUEST).multiply(BigDecimal.valueOf(guests));
    }

    /** {@code PT1H} → «1 ч», {@code PT30M} → «30 мин», {@code P30D} → «30 дн.». */
    static String human(Duration d) {
        if (d.toMinutes() % 60 != 0) {
            return d.toMinutes() + " мин";
        }
        long hours = d.toHours();
        return hours >= 24 && hours % 24 == 0 ? hours / 24 + " дн." : hours + " ч";
    }
}
