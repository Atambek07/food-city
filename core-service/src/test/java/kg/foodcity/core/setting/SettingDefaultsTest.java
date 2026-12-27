package kg.foodcity.core.setting;

import static kg.foodcity.core.setting.SettingKey.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalTime;
import kg.foodcity.core.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** Миграция кладёт каждый ключ из {@link SettingKey}, и значение разбирается своим типом (docs/settings.md). */
// Та же конфигурация, что у остальных @SpringBootTest: Spring переиспользует контекст и контейнер БД
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SettingDefaultsTest {

    @Autowired
    SettingService settings;

    @Test
    void everyKeyHasParseableDefault() {
        assertThat(settings.getTime(WORKDAY_START)).isEqualTo(LocalTime.of(5, 0));
        assertThat(settings.getInt(BOOKING_BUFFER)).isZero();
        assertThat(settings.getDuration(BOOKING_MIN_ADVANCE)).isEqualTo(Duration.ofHours(1));
        assertThat(settings.getDuration(BOOKING_MAX_ADVANCE)).isEqualTo(Duration.ofDays(30));
        assertThat(settings.getDuration(BOOKING_DURATION_DEFAULT)).isEqualTo(Duration.ofHours(2));
        assertThat(settings.getDuration(BOOKING_DURATION_MIN)).isEqualTo(Duration.ofHours(1));
        assertThat(settings.getDuration(BOOKING_DURATION_MAX)).isEqualTo(Duration.ofHours(6));
        assertThat(settings.getDuration(BOOKING_NO_SHOW_AFTER)).isEqualTo(Duration.ofMinutes(30));
        assertThat(settings.getInt(BOOKING_DEPOSIT_MIN_GUESTS)).isEqualTo(8);
        assertThat(settings.getMoney(BOOKING_DEPOSIT_PER_GUEST)).isEqualTo(new BigDecimal("500.00"));
        assertThat(settings.getDuration(BOOKING_DEPOSIT_REFUND_BEFORE)).isEqualTo(Duration.ofHours(24));
        assertThat(settings.getDuration(BOOKING_DEPOSIT_PAY_TIMEOUT)).isEqualTo(Duration.ofMinutes(30));
        assertThat(settings.getDuration(BOOKING_PENDING_CANCEL_BEFORE)).isEqualTo(Duration.ofHours(1));
        assertThat(settings.getDuration(BOOKING_REMINDER_BEFORE)).isEqualTo(Duration.ofHours(1));
        assertThat(settings.getString(BAR_DRINKS_VENUE)).isEqualTo("drinks");
        assertThat(settings.getString(BAR_VENUE_BY_FLOOR)).isEqualTo("1:kese,2:kese,3:tez-tez");
        assertThat(settings.getString(BAR_DEFAULT_VENUE)).isEqualTo("kese");
        // Новый ключ без строки здесь — тест напомнит: число проверок должно совпасть с числом ключей
        assertThat(SettingKey.values()).hasSize(17);
    }
}
