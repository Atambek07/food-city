package kg.foodcity.order.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Бэкофф повторов deposit-paid (AT-10b): 1, 2, 5, 10, 30 мин, далее 60. */
class DepositNotifyBackoffTest {

    @Test
    void schedule() {
        assertThat(IntStream.of(1, 2, 3, 4, 5, 6, 59).mapToObj(PaymentService::depositNotifyBackoff)
                .map(Duration::toMinutes).toList())
                .containsExactly(1L, 2L, 5L, 10L, 30L, 60L, 60L);
    }
}
