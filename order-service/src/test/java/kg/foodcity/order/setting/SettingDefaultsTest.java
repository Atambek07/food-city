package kg.foodcity.order.setting;

import static kg.foodcity.order.setting.SettingKey.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalTime;
import kg.foodcity.order.TestcontainersConfiguration;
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
        assertThat(settings.getBoolean(DELIVERY_ENABLED)).isTrue();
        assertThat(settings.getMoney(DELIVERY_FEE)).isEqualTo(new BigDecimal("150.00"));
        assertThat(settings.getMoney(DELIVERY_FREE_FROM)).isEqualTo(new BigDecimal("1000.00")); // V21, владелец 27.12
        assertThat(settings.getMoney(DELIVERY_MIN_TOTAL)).isEqualTo(new BigDecimal("500.00"));
        assertThat(settings.getDuration(PAYMENT_ONLINE_TIMEOUT)).isEqualTo(Duration.ofMinutes(15));
        assertThat(settings.getInt(CASHIER_UNPAID_PER_PHONE)).isEqualTo(1);
        assertThat(settings.getString(ORDER_NUMBER_PREFIX)).isEqualTo("F");
        assertThat(settings.getInt(ORDER_NUMBER_DIGITS)).isEqualTo(4);
        assertThat(settings.getDecimal(LOYALTY_EARN_RATE)).isEqualTo(new BigDecimal("0.03"));
        assertThat(settings.getDecimal(LOYALTY_MAX_SPEND_SHARE)).isEqualTo(new BigDecimal("0.30"));
        assertThat(settings.getDuration(TELEGRAM_SUBSCRIPTION_RETENTION)).isEqualTo(Duration.ofDays(30));
        assertThat(settings.getBoolean(GUEST_QR_ORDERING_ENABLED)).isFalse(); // V17: заказ в зале принимает официант
        // Новый ключ без строки здесь — тест напомнит: число проверок должно совпасть с числом ключей
        assertThat(settings.getDuration(STAFF_HANDOVER_TIMEOUT)).isEqualTo(Duration.ofMinutes(10)); // V27, ⚠ N минут
        // R6 ⚠ пороги «Зала» и срок поручения — значения задаст владелец
        assertThat(settings.getDuration(ALERT_BILL_WAIT)).isEqualTo(Duration.ofMinutes(5));
        assertThat(settings.getDuration(ALERT_READY_WAIT)).isEqualTo(Duration.ofMinutes(5));
        assertThat(settings.getDuration(ALERT_NO_ORDER_WAIT)).isEqualTo(Duration.ofMinutes(10));
        assertThat(settings.getInt(ALERT_WAITER_MAX_TABLES)).isEqualTo(8);
        assertThat(settings.getDuration(STAFF_TASK_TIMEOUT)).isEqualTo(Duration.ofMinutes(15));
        // R7 ⚠ пауза между обращениями гостя и порог критичного вызова в «Зале»
        assertThat(settings.getDuration(GUEST_CALL_COOLDOWN)).isEqualTo(Duration.ofMinutes(2));
        assertThat(settings.getDuration(ALERT_GUEST_WAIT)).isEqualTo(Duration.ofMinutes(3));
        assertThat(SettingKey.values()).hasSize(21);
    }
}
