package kg.foodcity.order.loyalty;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.OrderStatus;
import kg.foodcity.order.order.StatusChangedEvent;
import kg.foodcity.order.order.VenueOrdersCancelled;
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Баллы лояльности (ТЗ §6.9 [Э2], AT-14b-loyalty). Только CUSTOMER, 1 балл = 1 сом.
 * <ul>
 * <li>оплата баллами — не больше ⚠ {@code loyalty.max_spend_share} (30 %) от суммы блюд после скидки и не больше
 * баланса; проверка в quote, списание при создании заказа под блокировкой счёта;</li>
 * <li>начисление ⚠ {@code loyalty.earn_rate} (3 %) после COMPLETED — от оплаченного за блюда: к оплате без
 * отменённых подзаказов и без доставки, вниз до копейки;</li>
 * <li>возврат списанных баллов при полной отмене заказа. Частичная отмена баллы не трогает — как скидку промокода
 * (⚠ правило частичной отмены ждёт владельца, PR #24).</li>
 * </ul>
 * Каждая операция — одна на заказ (UNIQUE в {@code loyalty_tx}): повтор события ничего не меняет.
 */
@Service
public class LoyaltyService {

    static final String FIELD = "pointsToUse";

    /** Принятые баллы ({@code points}) или ошибка поля {@code pointsToUse}. */
    public record Check(BigDecimal points, FieldError error) {
    }

    public record Tx(String type, BigDecimal amount, Long orderId, java.time.OffsetDateTime createdAt) {
    }

    public record Account(BigDecimal balance, List<Tx> transactions) {
    }

    private final JdbcTemplate jdbc;
    private final SettingService settings;
    private final OrderRepository orders;

    public LoyaltyService(JdbcTemplate jdbc, SettingService settings, OrderRepository orders) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.orders = orders;
    }

    /** Можно ли оплатить {@code requested} баллами заказ с суммой блюд после скидки {@code base}. */
    @Transactional(readOnly = true)
    public Check check(Long customerId, BigDecimal requested, BigDecimal base) {
        if (customerId == null) {
            return error("Баллы доступны после входа в аккаунт");
        }
        if (requested.signum() < 0 || requested.scale() > 2) {
            return error("Неверное число баллов");
        }
        BigDecimal points = requested.setScale(2, RoundingMode.UNNECESSARY);
        BigDecimal share = settings.getDecimal(SettingKey.LOYALTY_MAX_SPEND_SHARE);
        BigDecimal max = base.multiply(share).setScale(2, RoundingMode.DOWN);
        if (points.compareTo(max) > 0) {
            return error("Баллами можно оплатить не больше " + max + " сом ("
                    + share.movePointRight(2).stripTrailingZeros().toPlainString() + " %)");
        }
        BigDecimal balance = balance(customerId);
        if (points.compareTo(balance) > 0) {
            return error("На счёте только " + balance + " баллов");
        }
        return new Check(points, null);
    }

    /** Списание при создании заказа (в его транзакции): баланс перепроверяется под блокировкой счёта. */
    @Transactional
    public void spend(Long customerId, Long orderId, BigDecimal points) {
        int updated = jdbc.update("""
                UPDATE loyalty_account SET balance = balance - ?, updated_at = now()
                WHERE customer_id = ? AND balance >= ?""", points, customerId, points);
        if (updated == 0) {
            throw new BadRequestException("Корзину нужно поправить",
                    List.of(new FieldError(FIELD, "Баллов на счёте уже не хватает")));
        }
        jdbc.update("INSERT INTO loyalty_tx (customer_id, order_id, amount, type) VALUES (?, ?, ?, 'SPEND')",
                customerId, orderId, points.negate());
    }

    /** Начисление в транзакции перехода в COMPLETED (до коммита: заказ и баллы сохраняются вместе). */
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onStatusChanged(StatusChangedEvent event) {
        if (event.venueOrderId() != null || !OrderStatus.COMPLETED.name().equals(event.toStatus())) {
            return;
        }
        Order order = orders.findById(event.orderId()).orElseThrow();
        if (order.getCustomerId() == null) {
            return;
        }
        BigDecimal base = order.amountDue().subtract(order.getDeliveryFee()).max(BigDecimal.ZERO);
        BigDecimal earned = base.multiply(settings.getDecimal(SettingKey.LOYALTY_EARN_RATE))
                .setScale(2, RoundingMode.DOWN);
        if (earned.signum() > 0) {
            credit(order.getCustomerId(), order.getId(), earned, "EARN");
        }
    }

    /** Полная отмена заказа (гость, касса, кухня, автоотмена) — в той же транзакции: списанные баллы вернуть. */
    @EventListener
    public void onVenueOrdersCancelled(VenueOrdersCancelled event) {
        orders.findById(event.orderId())
                .filter(order -> order.getStatus() == OrderStatus.CANCELLED && order.getCustomerId() != null
                        && order.getPointsUsed().signum() > 0)
                .ifPresent(order -> credit(order.getCustomerId(), order.getId(), order.getPointsUsed(), "REFUND"));
    }

    @Transactional(readOnly = true)
    public Account account(long customerId) {
        List<Tx> transactions = jdbc.query("""
                SELECT type, amount, order_id, created_at FROM loyalty_tx WHERE customer_id = ?
                ORDER BY id DESC LIMIT 50""",
                (rs, i) -> new Tx(rs.getString("type"), rs.getBigDecimal("amount"), rs.getLong("order_id"),
                        rs.getObject("created_at", java.time.OffsetDateTime.class)), customerId);
        return new Account(balance(customerId), transactions);
    }

    private BigDecimal balance(long customerId) {
        List<BigDecimal> balance = jdbc.queryForList("SELECT balance FROM loyalty_account WHERE customer_id = ?",
                BigDecimal.class, customerId);
        return balance.isEmpty() ? BigDecimal.ZERO.setScale(2) : balance.getFirst();
    }

    /** Операция один раз на заказ: если строка журнала уже есть — баланс не трогаем. */
    private void credit(long customerId, long orderId, BigDecimal amount, String type) {
        jdbc.update("INSERT INTO loyalty_account (customer_id) VALUES (?) ON CONFLICT DO NOTHING", customerId);
        int inserted = jdbc.update("""
                INSERT INTO loyalty_tx (customer_id, order_id, amount, type) VALUES (?, ?, ?, ?)
                ON CONFLICT ON CONSTRAINT loyalty_tx_once DO NOTHING""", customerId, orderId, amount, type);
        if (inserted > 0) {
            jdbc.update("UPDATE loyalty_account SET balance = balance + ?, updated_at = now() WHERE customer_id = ?",
                    amount, customerId);
        }
    }

    private static Check error(String message) {
        return new Check(null, new FieldError(FIELD, message));
    }
}
