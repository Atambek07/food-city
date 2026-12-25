package kg.foodcity.order.notify;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Таблица {@code push_subscription} (V10). Тип подписки — {@link TgSubscription.SubjectType}, как у Telegram. */
@Repository
public class PushSubscriptions {

    private final JdbcTemplate jdbc;

    PushSubscriptions(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** true — новая подписка; повтор того же браузера ничего не меняет. */
    boolean save(TgSubscription.SubjectType type, String token, String endpoint, String p256dh, String auth) {
        return jdbc.update("""
                INSERT INTO push_subscription (subject_type, subject_token, endpoint, p256dh, auth)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT ON CONSTRAINT push_subscription_once
                DO UPDATE SET p256dh = excluded.p256dh, auth = excluded.auth""",
                type.name(), token, endpoint, p256dh, auth) > 0;
    }

    boolean exists(TgSubscription.SubjectType type, String token, String endpoint) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM push_subscription
                               WHERE subject_type = ? AND subject_token = ? AND endpoint = ?)""",
                Boolean.class, type.name(), token, endpoint));
    }

    int count(TgSubscription.SubjectType type, String token) {
        return jdbc.queryForObject("SELECT count(*) FROM push_subscription WHERE subject_type = ? AND subject_token = ?",
                Integer.class, type.name(), token);
    }

    List<PushTarget> find(TgSubscription.SubjectType type, String token) {
        return jdbc.query("""
                SELECT id, endpoint, p256dh, auth FROM push_subscription
                WHERE subject_type = ? AND subject_token = ? ORDER BY id""",
                (rs, i) -> new PushTarget(rs.getLong("id"), rs.getString("endpoint"), rs.getString("p256dh"),
                        rs.getString("auth")), type.name(), token);
    }

    void delete(long id) {
        jdbc.update("DELETE FROM push_subscription WHERE id = ?", id);
    }

    /** Ретенция (TgSubscriptionCleanup): подписки старше срока — тот же срок, что у Telegram. */
    int deleteCreatedBefore(java.time.OffsetDateTime before) {
        return jdbc.update("DELETE FROM push_subscription WHERE created_at < ?", before);
    }

    /** Подписки заказов, завершённых или отменённых раньше {@code before}: уведомлять больше не о чем. */
    int deleteFinishedOrders(java.time.OffsetDateTime before) {
        return jdbc.update("""
                DELETE FROM push_subscription s USING orders o
                WHERE s.subject_type = 'ORDER' AND s.subject_token = o.public_token
                  AND o.status IN ('COMPLETED', 'CANCELLED') AND o.created_at < ?""", before);
    }
}
