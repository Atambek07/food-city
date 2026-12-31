package kg.foodcity.order.order;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumSet;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Бизнес-метрики заказов (ЛР 9, задание 6) — видны в /actuator/metrics и в Grafana:
 * <ul>
 * <li>{@code foodcity.orders.created} — Counter, теги {@code type} (зал, самовывоз, предзаказ, доставка) и
 * {@code source} (сайт, QR, сотрудник, агрегатор);</li>
 * <li>{@code foodcity.orders.rejected} — Counter, тег {@code reason} = код ProblemDetail отказа (validation, forbidden,
 * conflict...): коды — короткий закрытый список, текст ошибки в тег не идёт;</li>
 * <li>{@code foodcity.orders.active} — Gauge: заказы не в COMPLETED/CANCELLED, считает БД при каждом опросе.</li>
 * </ul>
 */
@Component
public class OrderMetrics {

    static final String CREATED = "foodcity.orders.created";
    static final String REJECTED = "foodcity.orders.rejected";
    static final String ACTIVE = "foodcity.orders.active";

    private static final EnumSet<OrderStatus> FINISHED = EnumSet.of(OrderStatus.COMPLETED, OrderStatus.CANCELLED);

    private final MeterRegistry registry;

    public OrderMetrics(MeterRegistry registry, OrderRepository orders) {
        this.registry = registry;
        Gauge.builder(ACTIVE, orders, repo -> repo.countByStatusNotIn(FINISHED))
                .description("Заказы в работе (не завершены и не отменены)")
                .register(registry);
    }

    /** Заказ создан: считаем после коммита — откаченная транзакция заказа не дала. */
    void created(OrderType type, OrderSource source) {
        Runnable count = () -> Counter.builder(CREATED).description("Оформленные заказы")
                .tag("type", type.name()).tag("source", source.name())
                .register(registry).increment();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    count.run();
                }
            });
        } else {
            count.run();
        }
    }

    void rejected(String reason) {
        Counter.builder(REJECTED).description("Отказы в оформлении заказа").tag("reason", reason)
                .register(registry).increment();
    }
}
