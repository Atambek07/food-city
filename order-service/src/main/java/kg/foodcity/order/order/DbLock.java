package kg.foodcity.order.order;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Блокировка по строке до конца транзакции ({@code pg_advisory_xact_lock}, решение AT-00 №21). Держит не строки
 * таблицы, а «замок» на ключ — работает и до вставки, когда строки ещё нет (Idempotency-Key, телефон, стол).
 */
@Component
public class DbLock {

    private final JdbcTemplate jdbc;

    public DbLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Ждёт, пока другая транзакция с тем же ключом закончится. Вызывать внутри транзакции. */
    public void lock(String key) {
        jdbc.queryForObject("SELECT 1 FROM pg_advisory_xact_lock(hashtext(?))", Integer.class, key);
    }
}
