package kg.foodcity.core.dish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

/** Unit-тест планировщика: раз в минуту по Бишкеку зовёт сброс стоп-листа, своей логики у него нет. */
class StopListSchedulerTest {

    @Test
    void everyMinuteInBishkekCallsReset() throws Exception {
        StopListService service = mock(StopListService.class);

        new StopListScheduler(service).run();

        verify(service).resetStopList();
        Scheduled scheduled = StopListScheduler.class.getMethod("run").getAnnotation(Scheduled.class);
        assertThat(scheduled.cron()).isEqualTo("0 * * * * *");
        assertThat(scheduled.zone()).isEqualTo("Asia/Bishkek");
    }
}
