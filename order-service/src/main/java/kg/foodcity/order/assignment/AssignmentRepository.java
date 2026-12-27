package kg.foodcity.order.assignment;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AssignmentRepository {
    private final JdbcClient jdbc;

    public AssignmentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void close(long shiftId, OffsetDateTime at) {
        jdbc.sql("UPDATE table_assignment SET to_at = ? WHERE shift_id = ? AND to_at IS NULL")
                .params(at, shiftId).update();
    }

    record Seat(long shiftId, String tableNumber) {}

    List<Seat> inHall(long hallId) {
        return jdbc.sql("""
                SELECT shift_id, table_number FROM table_assignment
                WHERE hall_id = ? AND to_at IS NULL ORDER BY table_number
                """).param(hallId).query(Seat.class).list();
    }

    List<String> mine(long userId) {
        return jdbc.sql("""
                SELECT table_number FROM table_assignment
                WHERE user_id = ? AND to_at IS NULL ORDER BY table_number
                """).param(userId).query(String.class).list();
    }

    void release(long hallId, String number, OffsetDateTime at) {
        jdbc.sql("""
                UPDATE table_assignment SET to_at = ?
                WHERE hall_id = ? AND table_number = ? AND to_at IS NULL
                """).params(at, hallId, number).update();
    }

    void add(long shiftId, long userId, long hallId, String number, long admin, OffsetDateTime at) {
        jdbc.sql("""
                INSERT INTO table_assignment(shift_id, user_id, hall_id, table_number, assigned_by, from_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(shiftId, userId, hallId, number, admin, at).update();
    }
}
