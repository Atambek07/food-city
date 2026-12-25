package kg.foodcity.core.venue;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Правило «открыта ли точка» на часах из ТЗ: KESE и Напитки 24/7, Tez Tez 10:00–24:00 (до полуночи).
 * Неделя теста: понедельник 2026-12-21 … воскресенье 2026-12-27.
 */
class VenueScheduleTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);
    private static final LocalDate TUESDAY = MONDAY.plusDays(1);

    private static final List<VenueHours> TEZ_TEZ = everyDay("10:00", "24:00");
    private static final List<VenueHours> ROUND_THE_CLOCK = everyDay("00:00", "24:00");

    @ParameterizedTest(name = "Tez Tez в {0} → открыта: {1}")
    @CsvSource({
            "09:59, false",
            "10:00, true",
            "23:59, true",
            "00:00, false",
            "09:59:59, false",
            "23:59:59, true",
            "02:00, false"})
    void tezTezOpensAtTenAndClosesAtMidnight(LocalTime time, boolean open) {
        assertThat(VenueSchedule.isOpenAt(false, TEZ_TEZ, MONDAY.atTime(time))).isEqualTo(open);
    }

    @ParameterizedTest(name = "24/7 в {0} → открыта в любой день")
    @CsvSource({"00:00", "00:01", "09:59", "12:00", "23:59", "23:59:59"})
    void roundTheClockIsOpenAnyTimeOnEveryDay(LocalTime time) {
        IntStream.range(0, 7).forEach(shift ->
                assertThat(VenueSchedule.isOpenAt(false, ROUND_THE_CLOCK, MONDAY.plusDays(shift).atTime(time)))
                        .as("день %d", shift + 1).isTrue());
    }

    @Test
    void roundTheClockOnTuesdayMidnightIsOpenByTuesdayRow() {
        // Атамбек: во вторник в 00:00 это строка вторника 00:00–24:00, а не «закрытие» понедельника в 24:00
        assertThat(VenueSchedule.isOpenAt(false, ROUND_THE_CLOCK, TUESDAY.atStartOfDay())).isTrue();
    }

    @Test
    void mondayUntilMidnightDoesNotSpillIntoTuesday() {
        List<VenueHours> onlyMonday = List.of(day(1, "00:00", "24:00"));

        assertThat(VenueSchedule.isOpenAt(false, onlyMonday, MONDAY.atTime(23, 59))).isTrue();
        assertThat(VenueSchedule.isOpenAt(false, onlyMonday, TUESDAY.atStartOfDay())).isFalse();
    }

    @Test
    void pausedVenueIsClosedWhateverTheHours() {
        assertThat(VenueSchedule.isOpenAt(true, ROUND_THE_CLOCK, MONDAY.atTime(12, 0))).isFalse();
        assertThat(VenueSchedule.isOpenAt(true, TEZ_TEZ, MONDAY.atTime(12, 0))).isFalse();
    }

    @Test
    void dayMissingFromScheduleIsClosed() {
        List<VenueHours> weekdays = IntStream.rangeClosed(1, 5).mapToObj(d -> day(d, "09:00", "18:00")).toList();
        LocalDateTime saturdayNoon = MONDAY.plusDays(5).atTime(12, 0);

        assertThat(VenueSchedule.isOpenAt(false, weekdays, MONDAY.atTime(12, 0))).isTrue();
        assertThat(VenueSchedule.isOpenAt(false, weekdays, saturdayNoon)).isFalse();
    }

    @Test
    void venueWithoutHoursIsClosed() {
        // Атамбек: новая точка без часов — честно «закрыто», а не ложно «открыто»
        assertThat(VenueSchedule.isOpenAt(false, List.of(), MONDAY.atTime(12, 0))).isFalse();
    }

    @Test
    void closingTimeItselfIsAlreadyClosed() {
        List<VenueHours> untilTen = List.of(day(1, "08:30", "22:00"));

        assertThat(VenueSchedule.isOpenAt(false, untilTen, MONDAY.atTime(8, 29))).isFalse();
        assertThat(VenueSchedule.isOpenAt(false, untilTen, MONDAY.atTime(8, 30))).isTrue();
        assertThat(VenueSchedule.isOpenAt(false, untilTen, MONDAY.atTime(21, 59))).isTrue();
        assertThat(VenueSchedule.isOpenAt(false, untilTen, MONDAY.atTime(22, 0))).isFalse();
    }

    @Test
    void timeIsCountedInMinutesWithMidnightAs1440() {
        assertThat(VenueSchedule.minutes("00:00")).isZero();
        assertThat(VenueSchedule.minutes("10:00")).isEqualTo(600);
        assertThat(VenueSchedule.minutes("23:59")).isEqualTo(1439);
        assertThat(VenueSchedule.minutes("24:00")).isEqualTo(1440);
    }

    private static List<VenueHours> everyDay(String open, String close) {
        return IntStream.rangeClosed(1, 7).mapToObj(d -> day(d, open, close)).toList();
    }

    private static VenueHours day(int dayOfWeek, String open, String close) {
        VenueHours hours = new VenueHours();
        hours.setDayOfWeek((short) dayOfWeek);
        hours.setOpenTime(open);
        hours.setCloseTime(close);
        return hours;
    }
}
