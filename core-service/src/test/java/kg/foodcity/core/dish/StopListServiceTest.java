package kg.foodcity.core.dish;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Unit-тест: какому рабочему дню принадлежит момент (рабочий день 05:00–05:00, ТЗ). Без Spring и БД. */
class StopListServiceTest {

    @ParameterizedTest(name = "{0} при начале дня {1} → рабочий день {2}")
    @CsvSource({
            "2026-12-25T04:59, 05:00, 2026-12-24",
            "2026-12-25T05:00, 05:00, 2026-12-25",
            "2026-12-25T13:00, 05:00, 2026-12-25",
            "2026-12-25T23:59, 05:00, 2026-12-25",
            "2026-12-26T00:00, 05:00, 2026-12-25",
            "2026-12-26T04:59, 05:00, 2026-12-25",
            "2027-01-01T03:00, 05:00, 2026-12-31",
            "2026-12-25T06:29, 06:30, 2026-12-24",
            "2026-12-25T06:30, 06:30, 2026-12-25",
            "2026-12-25T00:00, 00:00, 2026-12-25"
    })
    void workdayStartsAtSettingTime(LocalDateTime now, LocalTime start, LocalDate workday) {
        assertThat(StopListService.workdayOf(now, start)).isEqualTo(workday);
    }
}
