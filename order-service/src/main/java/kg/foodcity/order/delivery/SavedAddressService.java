package kg.foodcity.order.delivery;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.order.dto.DeliveryAddress;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Сохранённые адреса клиента (ТЗ §9 {@code saved_address}, AT-08): адрес доставки запоминается при заказе клиентом со
 * входом, тот же адрес не дублируется (поднимается наверх), хранятся последние {@value #KEEP}.
 */
@Service
public class SavedAddressService {

    static final int KEEP = 5;

    private final JdbcTemplate jdbc;

    public SavedAddressService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Адрес из схемы {@code SavedAddress} order.yaml. */
    public record SavedAddress(Long id, String label, String address, String landmark, String entrance, String floor,
            String apartment) {
    }

    /** Вызывается в транзакции создания заказа: адрес запомнится вместе с заказом или не запомнится вовсе. */
    public void remember(Long customerId, DeliveryAddress a, OffsetDateTime now) {
        List<Long> same = jdbc.queryForList("""
                SELECT id FROM saved_address WHERE customer_id = ? AND address = ?
                  AND entrance IS NOT DISTINCT FROM ? AND floor IS NOT DISTINCT FROM ? AND apartment IS NOT DISTINCT FROM ?""",
                Long.class, customerId, a.address().strip(), blank(a.entrance()), blank(a.floor()), blank(a.apartment()));
        if (!same.isEmpty()) {
            jdbc.update("UPDATE saved_address SET created_at = ?, landmark = ? WHERE id = ?", now, blank(a.landmark()),
                    same.getFirst());
            return;
        }
        jdbc.update("""
                INSERT INTO saved_address (customer_id, address, landmark, entrance, floor, apartment, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)""", customerId, a.address().strip(), blank(a.landmark()),
                blank(a.entrance()), blank(a.floor()), blank(a.apartment()), now);
        jdbc.update("""
                DELETE FROM saved_address WHERE customer_id = ? AND id NOT IN (
                  SELECT id FROM saved_address WHERE customer_id = ? ORDER BY created_at DESC, id DESC LIMIT ?)""",
                customerId, customerId, KEEP);
    }

    public List<SavedAddress> list(Long customerId) {
        return jdbc.query("""
                SELECT * FROM saved_address WHERE customer_id = ? ORDER BY created_at DESC, id DESC""",
                (rs, n) -> new SavedAddress(rs.getLong("id"), rs.getString("label"), rs.getString("address"),
                        rs.getString("landmark"), rs.getString("entrance"), rs.getString("floor"),
                        rs.getString("apartment")), customerId);
    }

    /** Удалить только свой адрес: чужой id для клиента выглядит так же, как несуществующий. */
    public void delete(Long customerId, Long id) {
        if (jdbc.update("DELETE FROM saved_address WHERE id = ? AND customer_id = ?", id, customerId) == 0) {
            throw new NotFoundException("Адрес не найден");
        }
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
