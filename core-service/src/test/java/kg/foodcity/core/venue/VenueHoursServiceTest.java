package kg.foodcity.core.venue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import kg.foodcity.core.common.error.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * {@link VenueHoursService#isOpenAt}: момент из заказа в любом смещении переводится во время Бишкека (UTC+6).
 * 2026-12-25 — пятница. Само правило часов проверяет {@link VenueScheduleTest}.
 */
@ExtendWith(MockitoExtension.class)
class VenueHoursServiceTest {

    private static final long TEZ_TEZ = 2L;

    @Mock
    VenueHoursRepository hoursRepository;

    @Mock
    VenueRepository venueRepository;

    VenueHoursService service;

    Venue tezTez = new Venue();

    @BeforeEach
    void setUp() {
        // момент часов не важен: isOpenAt берёт у Clock только зону Asia/Bishkek
        Clock clock = Clock.fixed(Instant.parse("2026-12-25T06:00:00Z"), ZoneId.of("Asia/Bishkek"));
        service = new VenueHoursService(hoursRepository, venueRepository, clock);
        lenient().when(venueRepository.findById(TEZ_TEZ)).thenReturn(Optional.of(tezTez));
        lenient().when(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(TEZ_TEZ)).thenReturn(everyDay("10:00", "24:00"));
    }

    @Test
    void momentInUtcIsCheckedByBishkekTime() {
        // 04:00 UTC = 10:00 в Бишкеке — открыта; 03:59 UTC = 09:59 — ещё закрыта
        assertThat(service.isOpenAt(TEZ_TEZ, OffsetDateTime.parse("2026-12-25T04:00:00Z"))).isTrue();
        assertThat(service.isOpenAt(TEZ_TEZ, OffsetDateTime.parse("2026-12-25T03:59:00Z"))).isFalse();
    }

    @Test
    void momentInOtherOffsetIsCheckedByBishkekTime() {
        // 21:30 по Москве (+03:00) = 00:30 следующего дня в Бишкеке: Tez Tez уже закрыта
        assertThat(service.isOpenAt(TEZ_TEZ, OffsetDateTime.parse("2026-12-25T21:30:00+03:00"))).isFalse();
        assertThat(service.isOpenAt(TEZ_TEZ, OffsetDateTime.parse("2026-12-25T20:30:00+03:00"))).isTrue();
    }

    @Test
    void pizzaDeliveryAtTwoAtNightIsClosed() {
        // сценарий AT-09b: доставка пиццы на 02:00 отклоняется
        assertThat(service.isOpenAt(TEZ_TEZ, OffsetDateTime.parse("2026-12-26T02:00:00+06:00"))).isFalse();
    }

    @Test
    void pausedVenueIsClosedEvenInsideHours() {
        tezTez.setPaused(true);

        assertThat(service.isOpenAt(TEZ_TEZ, OffsetDateTime.parse("2026-12-25T12:00:00+06:00"))).isFalse();
    }

    @Test
    void unknownVenueIs404() {
        when(venueRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.isOpenAt(99L, OffsetDateTime.parse("2026-12-25T12:00:00+06:00")))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("99");
    }

    private static List<VenueHours> everyDay(String open, String close) {
        return IntStream.rangeClosed(1, 7).mapToObj(d -> {
            VenueHours hours = new VenueHours();
            hours.setVenueId(TEZ_TEZ);
            hours.setDayOfWeek((short) d);
            hours.setOpenTime(open);
            hours.setCloseTime(close);
            return hours;
        }).toList();
    }
}
