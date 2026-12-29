package kg.foodcity.core.auth;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import kg.foodcity.core.common.error.TooManyRequestsException;
import org.springframework.stereotype.Component;

/**
 * Перебор пароля к одному номеру с разных адресов: после {@value #MAX_FAILURES} неверных паролей подряд вход по
 * номеру закрыт на {@link #LOCK}. Лимит по IP — в RateLimitFilter; этот — по номеру. Счётчики в памяти (core один).
 * <p>
 * shortcut: кто знает номер сотрудника, может на 15 минут закрыть ему вход; если начнут так делать — капча или
 * блокировка по паре «номер + адрес».
 */
@Component
public class LoginAttempts {

    static final int MAX_FAILURES = 10;
    static final Duration LOCK = Duration.ofMinutes(15);
    private static final int MAX_KEYS = 10_000;

    private final Clock clock;
    private final Map<String, Failures> failures = new ConcurrentHashMap<>();

    private record Failures(long first, int count) {
    }

    public LoginAttempts(Clock clock) {
        this.clock = clock;
    }

    /** До проверки пароля: номер закрыт — 429, BCrypt даже не считаем. */
    void checkAllowed(String phone) {
        Failures f = failures.get(phone);
        if (f != null && f.count() >= MAX_FAILURES && clock.millis() - f.first() < LOCK.toMillis()) {
            throw new TooManyRequestsException("Слишком много неверных паролей, вход по этому номеру закрыт на 15 минут");
        }
    }

    void failed(String phone) {
        long now = clock.millis();
        if (failures.size() > MAX_KEYS) {
            failures.values().removeIf(f -> now - f.first() >= LOCK.toMillis());
        }
        failures.compute(phone, (key, old) -> old == null || now - old.first() >= LOCK.toMillis()
                ? new Failures(now, 1) : new Failures(old.first(), old.count() + 1));
    }

    void succeeded(String phone) {
        failures.remove(phone);
    }
}
