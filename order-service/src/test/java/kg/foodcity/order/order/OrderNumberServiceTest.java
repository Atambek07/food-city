package kg.foodcity.order.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Рабочий день с {@code workday.start} и формат номера из настроек ⚠ {@code order.number.*}. */
class OrderNumberServiceTest {

    private final SettingService settings = mock(SettingService.class);
    private final OrderNumberService service = new OrderNumberService(mock(JdbcTemplate.class), settings);

    @Test
    void nightOrdersBelongToPreviousBusinessDay() {
        when(settings.getTime(SettingKey.WORKDAY_START)).thenReturn(LocalTime.of(5, 0));

        assertThat(service.businessDate(OffsetDateTime.parse("2026-12-22T04:59:59+06:00")))
                .isEqualTo(LocalDate.of(2026, 12, 21));
        assertThat(service.businessDate(OffsetDateTime.parse("2026-12-22T05:00:00+06:00")))
                .isEqualTo(LocalDate.of(2026, 12, 22));
    }

    @Test
    void numberFormatComesFromSettings() {
        when(settings.getString(SettingKey.ORDER_NUMBER_PREFIX)).thenReturn("F");
        when(settings.getInt(SettingKey.ORDER_NUMBER_DIGITS)).thenReturn(4);
        assertThat(service.format(142)).isEqualTo("F-0142");

        when(settings.getString(SettingKey.ORDER_NUMBER_PREFIX)).thenReturn("FC");
        when(settings.getInt(SettingKey.ORDER_NUMBER_DIGITS)).thenReturn(3);
        assertThat(service.format(7)).isEqualTo("FC-007");
    }
}
