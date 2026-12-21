package kg.foodcity.order.setting;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalTime;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Чтение настроек из таблицы {@code setting} (ADR 0006, docs/settings.md). Значения ⚠ из ТЗ берём только отсюда,
 * в коде их нет: после ответа заведения админ меняет число без новой сборки.
 * <p>
 * Нет ключа или значение не разбирается — {@link IllegalStateException} (→ 500): это ошибка данных, и молча
 * подставлять «запасное» число из кода нельзя.
 */
@Service
@Transactional(readOnly = true)
public class SettingService {

    private final SettingRepository settingRepository;

    public SettingService(SettingRepository settingRepository) {
        this.settingRepository = settingRepository;
    }

    public String getString(SettingKey key) {
        return settingRepository.findById(key.key())
                .map(Setting::getValue)
                .orElseThrow(() -> new IllegalStateException("Нет настройки " + key.key()));
    }

    public int getInt(SettingKey key) {
        return parse(key, Integer::parseInt);
    }

    /** Строго {@code true} или {@code false}: опечатка не должна тихо превращаться в false. */
    public boolean getBoolean(SettingKey key) {
        return parse(key, value -> switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("ожидается true или false");
        });
    }

    /** Доля или коэффициент, например {@code 0.03}. */
    public BigDecimal getDecimal(SettingKey key) {
        return parse(key, BigDecimal::new);
    }

    /** Сумма в сомах, например {@code 150.00}; больше двух знаков после точки — ошибка. */
    public BigDecimal getMoney(SettingKey key) {
        return parse(key, value -> new BigDecimal(value).setScale(2));
    }

    /** ISO-8601: {@code PT15M}, {@code PT2H}, {@code P30D}. */
    public Duration getDuration(SettingKey key) {
        return parse(key, Duration::parse);
    }

    /** Время суток {@code HH:mm}, например {@code 05:00}. */
    public LocalTime getTime(SettingKey key) {
        return parse(key, LocalTime::parse);
    }

    private <T> T parse(SettingKey key, Function<String, T> parser) {
        String value = getString(key);
        try {
            return parser.apply(value);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Настройка " + key.key() + " = «" + value + "» не разбирается", e);
        }
    }
}
