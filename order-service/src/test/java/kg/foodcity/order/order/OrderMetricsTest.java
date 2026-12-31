package kg.foodcity.order.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class OrderMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final OrderRepository orders = mock(OrderRepository.class);
    private final OrderMetrics metrics = new OrderMetrics(registry, orders);

    @AfterEach
    void clearTransaction() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void activeGaugeAsksDatabase() {
        when(orders.countByStatusNotIn(any())).thenReturn(7L);

        assertThat(registry.get(OrderMetrics.ACTIVE).gauge().value()).isEqualTo(7.0);
    }

    @Test
    void createdIsCountedOnlyAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();

        metrics.created(OrderType.DELIVERY, OrderSource.WEB);
        assertThat(registry.find(OrderMetrics.CREATED).counter()).isNull();

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        assertThat(registry.get(OrderMetrics.CREATED).tag("type", "DELIVERY").tag("source", "WEB").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void rolledBackOrderIsNotCounted() {
        TransactionSynchronizationManager.initSynchronization();

        metrics.created(OrderType.DINE_IN, OrderSource.STAFF);
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        assertThat(registry.find(OrderMetrics.CREATED).counter()).isNull();
    }

    @Test
    void rejectionIsCountedByReason() {
        metrics.rejected("conflict");
        metrics.rejected("conflict");

        assertThat(registry.get(OrderMetrics.REJECTED).tag("reason", "conflict").counter().count()).isEqualTo(2.0);
    }
}
