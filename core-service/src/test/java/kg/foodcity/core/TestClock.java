package kg.foodcity.core;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Часы для тестов, которые зависят от времени (расписание блюд, сброс стоп-листа — BK-07): тест сам ставит
 * «сейчас» по Бишкеку. В Spring-тесте подключается через {@code @Import(TestClock.Config.class)} и заменяет
 * бин {@link Clock} из {@code ClockConfig} ({@code @Primary}).
 */
public class TestClock extends Clock {

    public static final ZoneId BISHKEK = ZoneId.of("Asia/Bishkek");

    /** День, от которого считают тесты: любой, лишь бы постоянный. */
    public static final LocalDate DAY = LocalDate.of(2026, 12, 25);

    private final AtomicReference<Instant> now = new AtomicReference<>(at(DAY.atTime(12, 30)));

    /** «Сейчас» — этот момент по Бишкеку. */
    public void set(LocalDateTime bishkekTime) {
        now.set(at(bishkekTime));
    }

    /** «Сейчас» — это время суток в день {@link #DAY}. */
    public void setTime(LocalTime time) {
        set(DAY.atTime(time));
    }

    @Override
    public ZoneId getZone() {
        return BISHKEK;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        throw new UnsupportedOperationException("В тестах время только по Бишкеку");
    }

    @Override
    public Instant instant() {
        return now.get();
    }

    private static Instant at(LocalDateTime bishkekTime) {
        return bishkekTime.atZone(BISHKEK).toInstant();
    }

    /** Подключает {@link TestClock} вместо настоящих часов в Spring-тесте. */
    @TestConfiguration(proxyBeanMethods = false)
    public static class Config {

        @Bean
        @Primary
        TestClock testClock() {
            return new TestClock();
        }
    }
}
