package kg.foodcity.order.review;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Таблица {@code review} (V11). */
@Repository
class ReviewRepository {

    private static final String SELECT = """
            SELECT id, venue_order_id, venue_id, stars, text, reply, hidden, created_at FROM review""";

    /** Что нужно знать о подзаказе для отзыва: чей заказ, завершён ли, точка, статус подзаказа. */
    record Target(long orderId, Long customerId, String orderStatus, long venueId, String venueOrderStatus) {
    }

    record Rating(BigDecimal avg, int count) {
    }

    private final JdbcTemplate jdbc;

    ReviewRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Target> target(long venueOrderId) {
        return jdbc.query("""
                SELECT o.id, o.customer_id, o.status, v.venue_id, v.status AS vo_status
                FROM venue_order v JOIN orders o ON o.id = v.order_id WHERE v.id = ?""",
                (rs, i) -> new Target(rs.getLong("id"), (Long) rs.getObject("customer_id"), rs.getString("status"),
                        rs.getLong("venue_id"), rs.getString("vo_status")), venueOrderId).stream().findFirst();
    }

    /** Пусто — на подзаказ уже есть отзыв (UNIQUE venue_order_id). */
    Optional<ReviewResponse> insert(long venueOrderId, Target target, long customerId, int stars, String text) {
        return jdbc.query("""
                INSERT INTO review (venue_order_id, order_id, customer_id, venue_id, stars, text)
                VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (venue_order_id) DO NOTHING
                RETURNING id, venue_order_id, venue_id, stars, text, reply, hidden, created_at""",
                ReviewRepository::map, venueOrderId, target.orderId(), customerId, target.venueId(), stars, text)
                .stream().findFirst();
    }

    Optional<ReviewResponse> find(long id) {
        return jdbc.query(SELECT + " WHERE id = ?", ReviewRepository::map, id).stream().findFirst();
    }

    /** Лента точки, новые сверху, не больше 100; {@code withHidden} — для админа и менеджера. */
    List<ReviewResponse> byVenue(long venueId, boolean withHidden) {
        return jdbc.query(SELECT + " WHERE venue_id = ?" + (withHidden ? "" : " AND NOT hidden")
                + " ORDER BY created_at DESC, id DESC LIMIT 100", ReviewRepository::map, venueId);
    }

    ReviewResponse reply(long id, String reply, OffsetDateTime at) {
        return jdbc.queryForObject("""
                UPDATE review SET reply = ?, replied_at = ? WHERE id = ?
                RETURNING id, venue_order_id, venue_id, stars, text, reply, hidden, created_at""",
                ReviewRepository::map, reply, at, id);
    }

    ReviewResponse setHidden(long id, boolean hidden) {
        return jdbc.queryForObject("""
                UPDATE review SET hidden = ? WHERE id = ?
                RETURNING id, venue_order_id, venue_id, stars, text, reply, hidden, created_at""",
                ReviewRepository::map, hidden, id);
    }

    /** Рейтинг точки по видимым отзывам, 2 знака (как venue.rating_avg numeric(3,2) в core). */
    Rating rating(long venueId) {
        return jdbc.queryForObject("""
                SELECT coalesce(round(avg(stars), 2), 0) AS avg, count(*) AS n FROM review
                WHERE venue_id = ? AND NOT hidden""",
                (rs, i) -> new Rating(rs.getBigDecimal("avg").setScale(2), rs.getInt("n")), venueId);
    }

    private static ReviewResponse map(ResultSet rs, int i) throws SQLException {
        return new ReviewResponse(rs.getLong("id"), rs.getLong("venue_order_id"), rs.getLong("venue_id"),
                rs.getInt("stars"), rs.getString("text"), rs.getString("reply"), rs.getBoolean("hidden"),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}
