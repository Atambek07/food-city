package kg.foodcity.core.setting;

/**
 * Ключи настроек core-service (docs/settings.md). Константа вместо строки: опечатка в ключе — ошибка компиляции.
 * Новый ключ = константа здесь + строка в новой миграции Flyway.
 */
public enum SettingKey {

    WORKDAY_START("workday.start"),
    BOOKING_BUFFER("booking.buffer"),
    BOOKING_MIN_ADVANCE("booking.min_advance"),
    BOOKING_MAX_ADVANCE("booking.max_advance"),
    BOOKING_DURATION_DEFAULT("booking.duration.default"),
    BOOKING_DURATION_MIN("booking.duration.min"),
    BOOKING_DURATION_MAX("booking.duration.max"),
    BOOKING_NO_SHOW_AFTER("booking.no_show_after"),
    BOOKING_DEPOSIT_MIN_GUESTS("booking.deposit.min_guests"),
    BOOKING_DEPOSIT_PER_GUEST("booking.deposit.per_guest"),
    BOOKING_DEPOSIT_REFUND_BEFORE("booking.deposit.refund_before"),
    BOOKING_DEPOSIT_PAY_TIMEOUT("booking.deposit.pay_timeout"),
    BOOKING_PENDING_CANCEL_BEFORE("booking.pending_cancel_before"),
    BOOKING_REMINDER_BEFORE("booking.reminder_before"),
    /** Напитки — к точке этажа (V55, владелец 27.12): slug меню напитков, этаж → slug точки, точка без стола. */
    BAR_DRINKS_VENUE("bar.drinks_venue"),
    BAR_VENUE_BY_FLOOR("bar.venue_by_floor"),
    BAR_DEFAULT_VENUE("bar.default_venue");

    private final String key;

    SettingKey(String key) {
        this.key = key;
    }

    /** Ключ, как он записан в колонке {@code setting.key}. */
    public String key() {
        return key;
    }
}
