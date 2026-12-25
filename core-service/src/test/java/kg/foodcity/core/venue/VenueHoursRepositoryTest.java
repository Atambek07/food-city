package kg.foodcity.core.venue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Часы работы на настоящем PostgreSQL (Testcontainers), не на моке: главное здесь — что «24:00» проходит через
 * Hibernate и тип {@code time} без изменений. Обычный LocalTime в entity превращал 24:00 в 00:00 (проба BK-08).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class VenueHoursRepositoryTest {

    @Autowired
    VenueHoursRepository hoursRepository;

    @Autowired
    VenueRepository venueRepository;

    @Autowired
    AppUserRepository userRepository;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate transaction;

    Long venueId;

    @BeforeEach
    void setUp() {
        // сотрудники других тестов ссылаются на точки; часы точки удаляет ON DELETE CASCADE
        userRepository.deleteAll();
        venueRepository.deleteAll();
        venueId = saveVenue("tez-tez");
    }

    @Test
    void savedUntilMidnightReadsBackAsExactly2400() {
        hoursRepository.save(hours(1, "10:00", "24:00"));

        // без @Transactional у теста: save и чтение — разные транзакции, читаем из БД, а не из кэша Hibernate
        List<VenueHours> week = hoursRepository.findByVenueIdOrderByDayOfWeekAsc(venueId);

        assertThat(week).singleElement().satisfies(day -> {
            assertThat(day.getOpenTime()).isEqualTo("10:00");
            assertThat(day.getCloseTime()).isEqualTo("24:00");
        });
        // в базе лежит настоящее время 24:00, а не 00:00 (00:00 «закрыло» бы точку в полночь начала дня)
        assertThat(jdbc.queryForObject("SELECT close_time::text FROM venue_hours WHERE venue_id = ?",
                String.class, venueId)).isEqualTo("24:00:00");
    }

    @Test
    void roundTheClockDayKeepsBothBounds() {
        hoursRepository.save(hours(7, "00:00", "24:00"));

        VenueHours sunday = hoursRepository.findByVenueIdOrderByDayOfWeekAsc(venueId).getFirst();

        assertThat(sunday.getDayOfWeek()).isEqualTo((short) 7);
        assertThat(sunday.getOpenTime()).isEqualTo("00:00");
        assertThat(sunday.getCloseTime()).isEqualTo("24:00");
    }

    @Test
    void weekIsReadInDayOrderForSeveralVenues() {
        Long kese = saveVenue("kese");
        hoursRepository.saveAll(List.of(hours(3, "09:00", "18:00"), hours(1, "10:00", "24:00")));
        hoursRepository.save(hours(kese, 1, "00:00", "24:00"));

        assertThat(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(venueId))
                .extracting(VenueHours::getDayOfWeek).containsExactly((short) 1, (short) 3);
        assertThat(hoursRepository.findByVenueIdInOrderByVenueIdAscDayOfWeekAsc(List.of(venueId, kese)))
                .extracting(VenueHours::getVenueId)
                .containsExactly(Math.min(venueId, kese), Math.min(venueId, kese), Math.max(venueId, kese));
    }

    @Test
    void deleteByVenueIdRemovesOnlyThatVenueWeek() {
        Long kese = saveVenue("kese");
        hoursRepository.saveAll(List.of(hours(1, "10:00", "24:00"), hours(2, "10:00", "24:00")));
        hoursRepository.save(hours(kese, 1, "00:00", "24:00"));

        // DELETE запросом меняет данные, поэтому идёт только внутри транзакции (в сервисе — @Transactional)
        transaction.executeWithoutResult(status -> hoursRepository.deleteByVenueId(venueId));

        assertThat(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(venueId)).isEmpty();
        assertThat(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(kese)).hasSize(1);
    }

    // Ограничения таблицы — страховка за сервисом: до них запрос не должен доходить (сервис отвечает 400 раньше)

    @Test
    void databaseRejectsCloseBeforeOpen() {
        assertThatThrownBy(() -> hoursRepository.save(hours(1, "18:00", "10:00")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void databaseRejectsDayOutsideIsoWeek() {
        assertThatThrownBy(() -> hoursRepository.save(hours(8, "10:00", "18:00")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void databaseRejectsSecondRowForSameDay() {
        hoursRepository.save(hours(1, "10:00", "14:00"));

        assertThatThrownBy(() -> hoursRepository.save(hours(1, "15:00", "24:00")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void hoursAreDeletedTogetherWithVenue() {
        hoursRepository.save(hours(1, "10:00", "24:00"));

        venueRepository.deleteById(venueId);

        assertThat(hoursRepository.count()).isZero();
    }

    private Long saveVenue(String slug) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(slug);
        venue.setNameRu(slug);
        return venueRepository.save(venue).getId();
    }

    /** День точки Tez Tez из setUp. */
    private VenueHours hours(int day, String open, String close) {
        return hours(venueId, day, open, close);
    }

    private static VenueHours hours(Long venue, int day, String open, String close) {
        VenueHours hours = new VenueHours();
        hours.setVenueId(venue);
        hours.setDayOfWeek((short) day);
        hours.setOpenTime(open);
        hours.setCloseTime(close);
        return hours;
    }
}
