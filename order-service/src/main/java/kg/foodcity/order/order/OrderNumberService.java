package kg.foodcity.order.order;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Номер заказа {@code F-0142} (ТЗ §6.4): счётчик {@code order_counter} на рабочий день, сброс в начале рабочего
 * дня ({@code workday.start}, 05:00). Префикс и число цифр — настройки ⚠ {@code order.number.*}.
 */
@Service
public class OrderNumberService {

    // Атомарно на уровне БД: два одновременных заказа не получат один номер; строка счётчика заблокирована
    // до конца транзакции заказа, поэтому откат заказа откатывает и номер (без «дыр» от гонок)
    private static final String NEXT = """
            INSERT INTO order_counter (business_date, last_number) VALUES (?, 1)
            ON CONFLICT (business_date) DO UPDATE SET last_number = order_counter.last_number + 1
            RETURNING last_number""";

    private final JdbcTemplate jdbc;
    private final SettingService settings;

    public OrderNumberService(JdbcTemplate jdbc, SettingService settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    /** Рабочий день: заказ в 02:00 при начале дня в 05:00 относится ко вчерашней дате. */
    public LocalDate businessDate(OffsetDateTime localNow) {
        LocalTime start = settings.getTime(SettingKey.WORKDAY_START);
        LocalDate date = localNow.toLocalDate();
        return localNow.toLocalTime().isBefore(start) ? date.minusDays(1) : date;
    }

    /** Следующий номер рабочего дня. Вызывать внутри транзакции создания заказа. */
    public int next(LocalDate businessDate) {
        Integer number = jdbc.queryForObject(NEXT, Integer.class, businessDate);
        if (number == null) {
            throw new IllegalStateException("order_counter не вернул номер");
        }
        return number;
    }

    /** 142 → {@code F-0142}. */
    public String format(int number) {
        String prefix = settings.getString(SettingKey.ORDER_NUMBER_PREFIX);
        int digits = settings.getInt(SettingKey.ORDER_NUMBER_DIGITS);
        return prefix + "-" + String.format("%0" + digits + "d", number);
    }
}
