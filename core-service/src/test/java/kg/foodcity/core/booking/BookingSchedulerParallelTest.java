package kg.foodcity.core.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import kg.foodcity.core.setting.SettingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Параллельные вызовы order из планировщика броней (ЛР 7, задание 2): быстрее очереди, сбой одной не мешает. */
class BookingSchedulerParallelTest {

    private final ExecutorService virtualThreads = Executors.newVirtualThreadPerTaskExecutor();
    private final BookingScheduler scheduler = new BookingScheduler(mock(ReservationRepository.class),
            mock(ReservationService.class), mock(ReservationTx.class), mock(SettingService.class),
            Clock.systemUTC(), virtualThreads);

    @AfterEach
    void close() {
        virtualThreads.close();
    }

    @Test
    void tenSlowCallsRunInParallelNotOneByOne() {
        List<Long> ids = LongStream.rangeClosed(1, 10).boxed().toList();
        Set<Long> done = ConcurrentHashMap.newKeySet();

        long start = System.nanoTime();
        scheduler.inParallel("тест", ids, id -> {
            sleep(300);
            done.add(id);
        });
        long millis = (System.nanoTime() - start) / 1_000_000;

        // по очереди — 3 с; параллельно по 8 за раз — две волны, ~600 мс
        assertThat(done).hasSize(10);
        assertThat(millis).isLessThan(1_500);
    }

    @Test
    void failureOfOneDoesNotStopOthers() {
        AtomicInteger done = new AtomicInteger();

        scheduler.inParallel("тест", List.of(1L, 2L, 3L), id -> {
            if (id == 2L) {
                throw new IllegalStateException("order ответил 500");
            }
            done.incrementAndGet();
        });

        assertThat(done).hasValue(2);
    }

    @Test
    void slowCallIsAbandonedAfterTimeout() {
        scheduler.remoteTimeoutMillis = 200;
        AtomicInteger done = new AtomicInteger();

        long start = System.nanoTime();
        scheduler.inParallel("тест", List.of(1L, 2L), id -> {
            if (id == 1L) {
                sleep(5_000);
            }
            done.incrementAndGet();
        });

        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2_000);
        assertThat(done).hasValue(1);
    }

    @Test
    void emptyListDoesNothing() {
        scheduler.inParallel("тест", List.of(), id -> {
            throw new AssertionError("не должно вызываться");
        });
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
