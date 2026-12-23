package kg.foodcity.core.common.db;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Блокировка по строке до конца транзакции ({@code pg_advisory_xact_lock}, как DbLock в order-service, AT-00 №21).
 * Держит «замок» на ключ, а не строку таблицы — работает до вставки (лимит броней на телефон).
 */
@Component
public class DbLock {

    private final JdbcTemplate jdbc;

    public DbLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Ждать чужие блокировки строк не дольше 3 с до конца транзакции (ревью PR #16): лучше 409 «повторите», чем
     * очередь запросов за зависшей транзакцией. Вызывать первым в транзакции.
     */
    public void lockTimeout() {
        jdbc.execute("SET LOCAL lock_timeout = '3s'");
    }

    /** Ждёт, пока другая транзакция с тем же ключом закончится. Вызывать внутри транзакции. */
    public void lock(String key) {
        jdbc.queryForObject("SELECT 1 FROM pg_advisory_xact_lock(hashtext(?))", Integer.class, key);
    }
}
