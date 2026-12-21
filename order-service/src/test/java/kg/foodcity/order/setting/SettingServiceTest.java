package kg.foodcity.order.setting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Разбор значений по типам и громкая ошибка на отсутствующий или кривой ключ. */
class SettingServiceTest {

    private static final SettingKey KEY = SettingKey.WORKDAY_START;

    private final SettingRepository repository = mock(SettingRepository.class);
    private final SettingService service = new SettingService(repository);

    @Test
    void parsesEveryType() {
        assertThat(withValue("05:00").getTime(KEY)).isEqualTo(LocalTime.of(5, 0));
        assertThat(withValue("PT15M").getDuration(KEY)).isEqualTo(Duration.ofMinutes(15));
        assertThat(withValue("8").getInt(KEY)).isEqualTo(8);
        assertThat(withValue("true").getBoolean(KEY)).isTrue();
        assertThat(withValue("false").getBoolean(KEY)).isFalse();
        assertThat(withValue("150.00").getMoney(KEY)).isEqualTo(new BigDecimal("150.00"));
        assertThat(withValue("150").getMoney(KEY)).isEqualTo(new BigDecimal("150.00"));
        assertThat(withValue("0.03").getDecimal(KEY)).isEqualTo(new BigDecimal("0.03"));
        assertThat(withValue("F").getString(KEY)).isEqualTo("F");
    }

    @Test
    void missingKeyFailsLoudly() {
        when(repository.findById(KEY.key())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getString(KEY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("workday.start");
    }

    @Test
    void unparseableValueFailsLoudly() {
        assertThatThrownBy(() -> withValue("five").getInt(KEY)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> withValue("yes").getBoolean(KEY)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> withValue("150.005").getMoney(KEY)).isInstanceOf(IllegalStateException.class);
    }

    private SettingService withValue(String value) {
        Setting setting = mock(Setting.class);
        when(setting.getValue()).thenReturn(value);
        when(repository.findById(KEY.key())).thenReturn(Optional.of(setting));
        return service;
    }
}
