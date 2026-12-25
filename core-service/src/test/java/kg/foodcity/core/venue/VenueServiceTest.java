package kg.foodcity.core.venue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.venue.dto.VenueHoursResponse;
import kg.foodcity.core.venue.dto.VenueRequest;
import kg.foodcity.core.venue.dto.VenueResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit-тест сервиса: без Spring и без БД, репозиторий заменён mock-ом. Проверяем только правила сервиса.
 * Имена тестов читаются как правило: «что делаем → что ожидаем».
 * <p>
 * Часы остановлены в пятницу 2026-12-25 09:59 по Бишкеку (03:59 UTC): Tez Tez (10:00–24:00) ещё закрыта, KESE (24/7)
 * открыта. Так isOpenNow проверяется без зависимости от того, когда запущен тест.
 */
@ExtendWith(MockitoExtension.class)
class VenueServiceTest {

    private static final Instant FRIDAY_09_59 = Instant.parse("2026-12-25T03:59:00Z");

    @Mock
    VenueRepository venueRepository;

    @Mock
    VenueHoursRepository hoursRepository;

    VenueService venueService;

    @BeforeEach
    void setUp() {
        venueService = serviceAt(FRIDAY_09_59);
    }

    @Test
    void findAllMapsEntitiesToDtoInRepositoryOrder() {
        when(venueRepository.findAllByOrderBySortOrderAscIdAsc())
                .thenReturn(List.of(venue("kese"), venue("tez-tez-pizza")));

        List<VenueResponse> result = venueService.findAll();

        assertThat(result).extracting(VenueResponse::slug).containsExactly("kese", "tez-tez-pizza");
        assertThat(result.get(0).name()).isEqualTo(new LocalizedText("kese kg", "kese ru"));
        assertThat(result.get(0).description()).isNull();
    }

    @Test
    void findByIdThrowsNotFoundForUnknownId() {
        when(venueRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> venueService.findById(99L))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void findBySlugReturnsVenueForPublicMenu() {
        when(venueRepository.findBySlug("kese")).thenReturn(Optional.of(venue("kese")));

        VenueResponse result = venueService.findBySlug("kese");

        assertThat(result.slug()).isEqualTo("kese");
        assertThat(result.name()).isEqualTo(new LocalizedText("kese kg", "kese ru"));
    }

    @Test
    void findBySlugThrowsNotFoundForUnknownSlug() {
        when(venueRepository.findBySlug("nope")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> venueService.findBySlug("nope"))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Точка не найдена");
    }

    @Test
    void createSavesAllFieldsFromRequest() {
        when(venueRepository.existsBySlug("kese")).thenReturn(false);
        when(venueRepository.save(any(Venue.class))).thenAnswer(call -> call.getArgument(0));

        VenueResponse result = venueService.create(request("kese"));

        assertThat(result.slug()).isEqualTo("kese");
        assertThat(result.name().ru()).isEqualTo("Чайкана");
        assertThat(result.description().kg()).isEqualTo("Сүрөттөмө");
        assertThat(result.isPaused()).isTrue();
        assertThat(result.isOpenNow()).isFalse();
        assertThat(result.hours()).isEmpty();
        assertThat(result.sortOrder()).isEqualTo(3);
    }

    @Test
    void newVenueWithoutHoursIsClosed() {
        // Атамбек: новая точка без часов — честно «закрыто»; часы задаёт менеджер или админ (PUT .../hours)
        when(venueRepository.existsBySlug("kese")).thenReturn(false);
        when(venueRepository.save(any(Venue.class))).thenAnswer(call -> call.getArgument(0));
        VenueRequest notPaused = new VenueRequest("kese", new LocalizedText("Чайкана kg", "Чайкана"), null, null,
                null, false, 3);

        VenueResponse result = venueService.create(notPaused);

        assertThat(result.isOpenNow()).isFalse();
        assertThat(result.hours()).isEmpty();
        verify(hoursRepository, never()).findByVenueIdOrderByDayOfWeekAsc(any());
    }

    @Test
    void findAllReadsHoursOfAllVenuesInOneQueryAndComputesOpenNow() {
        Venue kese = venue("kese", 1L);
        Venue tezTez = venue("tez-tez", 2L);
        when(venueRepository.findAllByOrderBySortOrderAscIdAsc()).thenReturn(List.of(kese, tezTez));
        when(hoursRepository.findByVenueIdInOrderByVenueIdAscDayOfWeekAsc(List.of(1L, 2L)))
                .thenReturn(concat(everyDay(1L, "00:00", "24:00"), everyDay(2L, "10:00", "24:00")));

        List<VenueResponse> result = venueService.findAll();

        // 09:59: KESE 24/7 открыта, Tez Tez откроется только в 10:00
        assertThat(result).extracting(VenueResponse::isOpenNow).containsExactly(true, false);
        assertThat(result.get(1).hours()).hasSize(7)
                .first().isEqualTo(new VenueHoursResponse(1, "10:00", "24:00"));
        verify(hoursRepository, never()).findByVenueIdOrderByDayOfWeekAsc(anyLong());
    }

    @Test
    void noVenuesMeansNoHoursQuery() {
        when(venueRepository.findAllByOrderBySortOrderAscIdAsc()).thenReturn(List.of());

        assertThat(venueService.findAll()).isEmpty();
        verify(hoursRepository, never()).findByVenueIdInOrderByVenueIdAscDayOfWeekAsc(anyList());
    }

    @Test
    void openNowFollowsBishkekClock() {
        Venue tezTez = venue("tez-tez", 2L);
        when(venueRepository.findById(2L)).thenReturn(Optional.of(tezTez));
        when(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(2L)).thenReturn(everyDay(2L, "10:00", "24:00"));

        assertThat(venueService.findById(2L).isOpenNow()).isFalse();
        // через минуту, в 10:00 по Бишкеку, Tez Tez уже открыта
        assertThat(serviceAt(FRIDAY_09_59.plusSeconds(60)).findById(2L).isOpenNow()).isTrue();
        assertThat(venueService.findById(2L).hours()).extracting(VenueHoursResponse::closeTime).containsOnly("24:00");
    }

    @Test
    void pausedVenueIsClosedEvenRoundTheClock() {
        Venue kese = venue("kese", 1L);
        kese.setPaused(true);
        when(venueRepository.findBySlug("kese")).thenReturn(Optional.of(kese));
        when(hoursRepository.findByVenueIdOrderByDayOfWeekAsc(1L)).thenReturn(everyDay(1L, "00:00", "24:00"));

        VenueResponse result = venueService.findBySlug("kese");

        assertThat(result.isOpenNow()).isFalse();
        assertThat(result.hours()).hasSize(7);
    }

    @Test
    void createRejectsDuplicateSlug() {
        when(venueRepository.existsBySlug("kese")).thenReturn(true);

        assertThatThrownBy(() -> venueService.create(request("kese")))
                .isInstanceOf(ConflictException.class);
        verify(venueRepository, never()).save(any());
    }

    @Test
    void updateKeepingSameSlugDoesNotCheckDuplicates() {
        when(venueRepository.findById(1L)).thenReturn(Optional.of(venue("kese")));

        VenueResponse result = venueService.update(1L, request("kese"));

        assertThat(result.name().kg()).isEqualTo("Чайкана kg");
        verify(venueRepository, never()).existsBySlug(any());
    }

    @Test
    void updateRejectsSlugOfAnotherVenue() {
        when(venueRepository.findById(1L)).thenReturn(Optional.of(venue("kese")));
        when(venueRepository.existsBySlug("drinks")).thenReturn(true);

        assertThatThrownBy(() -> venueService.update(1L, request("drinks")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void updateThrowsNotFoundForUnknownId() {
        when(venueRepository.findById(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> venueService.update(5L, request("kese")))
                .isInstanceOf(NotFoundException.class);
    }

    private VenueService serviceAt(Instant now) {
        return new VenueService(venueRepository, hoursRepository, Clock.fixed(now, ZoneId.of("Asia/Bishkek")));
    }

    private static Venue venue(String slug, Long id) {
        Venue venue = venue(slug);
        // id выдаёт БД (IDENTITY), сеттера нет — в unit-тесте ставим поле напрямую
        ReflectionTestUtils.setField(venue, "id", id);
        return venue;
    }

    private static List<VenueHours> everyDay(Long venueId, String open, String close) {
        return IntStream.rangeClosed(1, 7).mapToObj(d -> {
            VenueHours hours = new VenueHours();
            hours.setVenueId(venueId);
            hours.setDayOfWeek((short) d);
            hours.setOpenTime(open);
            hours.setCloseTime(close);
            return hours;
        }).toList();
    }

    private static List<VenueHours> concat(List<VenueHours> first, List<VenueHours> second) {
        return Stream.concat(first.stream(), second.stream()).toList();
    }

    private static Venue venue(String slug) {
        Venue venue = new Venue();
        venue.setSlug(slug);
        venue.setNameKg(slug + " kg");
        venue.setNameRu(slug + " ru");
        return venue;
    }

    private static VenueRequest request(String slug) {
        return new VenueRequest(slug, new LocalizedText("Чайкана kg", "Чайкана"),
                new LocalizedText("Сүрөттөмө", "Описание"), null, null, true, 3);
    }
}
