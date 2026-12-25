package kg.foodcity.core.venue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import kg.foodcity.core.common.db.DbLock;
import kg.foodcity.core.common.error.ForbiddenException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.security.OwnershipGuard;
import kg.foodcity.core.venue.dto.VenueHoursRequest;
import kg.foodcity.core.venue.dto.VenueHoursResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * {@link VenueHoursService}: isOpenAt переводит момент из заказа в любом смещении во время Бишкека (UTC+6),
 * запись недели — проверка точки, владения и полная замена. 2026-12-25 — пятница. Само правило часов проверяет
 * {@link VenueScheduleTest}, формат тела и HTTP — {@link VenueHoursApiTest}.
 */
@ExtendWith(MockitoExtension.class)
class VenueHoursServiceTest {

    private static final long TEZ_TEZ = 2L;

    @Mock
    VenueHoursRepository hoursRepository;

    @Mock
    VenueRepository venueRepository;

    @Mock
    OwnershipGuard ownershipGuard;

    @Mock
    DbLock dbLock;

    VenueHoursService service;

    Venue tezTez = new Venue();

    @BeforeEach
    void setUp() {
        // момент часов не важен: isOpenAt берёт у Clock только зону Asia/Bishkek
        Clock clock = Clock.fixed(Instant.parse("2026-12-25T06:00:00Z"), ZoneId.of("Asia/Bishkek"));
        service = new VenueHoursService(hoursRepository, venueRepository, ownershipGuard, dbLock, clock);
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

    @Test
    void replaceDeletesOldWeekUnderLockThenSavesNewOneSortedByDay() {
        when(hoursRepository.saveAll(anyList())).thenAnswer(call -> call.getArgument(0));

        List<VenueHoursResponse> week = service.replace(TEZ_TEZ,
                List.of(new VenueHoursRequest(3, "10:00", "24:00"), new VenueHoursRequest(1, "00:00", "24:00")));

        assertThat(week).containsExactly(new VenueHoursResponse(1, "00:00", "24:00"),
                new VenueHoursResponse(3, "10:00", "24:00"));
        // порядок важен: замок → удалить старую неделю → вставить новую (иначе UNIQUE по дню)
        InOrder order = inOrder(dbLock, hoursRepository);
        order.verify(dbLock).lock("venue-hours:" + TEZ_TEZ);
        order.verify(hoursRepository).deleteByVenueId(TEZ_TEZ);
        order.verify(hoursRepository).saveAll(anyList());
        verify(ownershipGuard, never()).checkVenue(TEZ_TEZ);
    }

    @Test
    void emptyWeekClosesVenueEveryDay() {
        when(hoursRepository.saveAll(anyList())).thenReturn(List.of());

        assertThat(service.replace(TEZ_TEZ, List.of())).isEmpty();
        verify(hoursRepository).deleteByVenueId(TEZ_TEZ);
    }

    @Test
    void managerReplacesOnlyOwnVenue() {
        when(hoursRepository.saveAll(anyList())).thenAnswer(call -> call.getArgument(0));

        assertThat(service.replaceOwn(TEZ_TEZ, List.of(new VenueHoursRequest(1, "10:00", "24:00")))).hasSize(1);
        verify(ownershipGuard).checkVenue(TEZ_TEZ);
    }

    @Test
    void managerOfOtherVenueChangesNothing() {
        doThrow(new ForbiddenException("Это объект другой точки")).when(ownershipGuard).checkVenue(TEZ_TEZ);

        assertThatThrownBy(() -> service.replaceOwn(TEZ_TEZ, List.of(new VenueHoursRequest(1, "10:00", "24:00"))))
                .isInstanceOf(ForbiddenException.class);
        verify(hoursRepository, never()).deleteByVenueId(TEZ_TEZ);
        verify(hoursRepository, never()).saveAll(anyList());
    }

    @Test
    void replacingHoursOfUnknownVenueIs404() {
        when(venueRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.replace(99L, List.of())).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.replaceOwn(99L, List.of())).isInstanceOf(NotFoundException.class);
        verify(hoursRepository, never()).deleteByVenueId(99L);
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
