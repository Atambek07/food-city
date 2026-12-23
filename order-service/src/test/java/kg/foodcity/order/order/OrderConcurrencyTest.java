package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.TABLE_TOKEN;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kg.foodcity.order.order.dto.CartItem;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Гонки (ТЗ §15): двойной клик с одним Idempotency-Key и одновременные заказы с нумерацией F-NNNN. */
class OrderConcurrencyTest extends OrderApiTestBase {

    @Autowired
    OrderService orderService;

    @Autowired
    OrderNumberService numbers;

    @BeforeEach
    void coreAnswers() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), table(1)));
    }

    @Test
    void twoSimultaneousRequestsWithOneKeyCreateOneOrder() throws Exception {
        String key = UUID.randomUUID().toString();
        CreateOrderRequest request = request(PaymentMethod.CASH, "+996555100000");

        List<OrderService.CreateResult> results = runTogether(2, i -> orderService.create(request, key, Lang.ru, null));

        assertThat(results).extracting(r -> r.order().id()).containsOnly(results.getFirst().order().id());
        assertThat(results).extracting(OrderService.CreateResult::created).containsExactlyInAnyOrder(true, false);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class)).isEqualTo(1);
    }

    @Test
    void parallelOrdersGetDistinctSequentialNumbers() throws Exception {
        int n = 10;
        List<OrderService.CreateResult> results = runTogether(n, i -> orderService.create(
                request(PaymentMethod.ONLINE, "+99655520000" + i), UUID.randomUUID().toString(), Lang.ru, null));

        List<String> numbersGiven = results.stream().map(r -> r.order().number()).toList();
        assertThat(numbersGiven).doesNotHaveDuplicates();
        assertThat(jdbc.queryForList("SELECT number FROM orders ORDER BY number", Integer.class))
                .containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
    }

    @Test
    void counterStartsAgainOnNewBusinessDay() {
        LocalDate today = LocalDate.of(2026, 12, 21);

        assertThat(List.of(numbers.next(today), numbers.next(today), numbers.next(today.plusDays(1))))
                .containsExactly(1, 2, 1);
    }

    private interface Task<T> {
        T run(int i) throws Exception;
    }

    /** Запускает задачи в n потоках одновременно (по сигналу) и ждёт все результаты. */
    private static <T> List<T> runTogether(int n, Task<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int index = i;
                Callable<T> call = () -> {
                    start.await();
                    return task.run(index);
                };
                futures.add(pool.submit(call));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private static CreateOrderRequest request(PaymentMethod payment, String phone) {
        return new CreateOrderRequest(OrderType.DINE_IN, TABLE_TOKEN, true, null, null,
                List.of(new CartItem(101L, 1, List.of(), null)), null, null, "Айгуль", phone, payment, null, null,
                true);
    }
}
