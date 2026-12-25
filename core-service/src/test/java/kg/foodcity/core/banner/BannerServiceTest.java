package kg.foodcity.core.banner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import kg.foodcity.core.banner.dto.BannerRequest;
import kg.foodcity.core.banner.dto.BannerResponse;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.i18n.LocalizedText;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Unit-тест сервиса баннеров: без Spring и без БД, репозиторий — mock. Часы остановлены в 2026-12-25 12:00 по
 * Бишкеку (06:00 UTC), поэтому правило «активен сейчас» проверяется без зависимости от того, когда запущен тест.
 */
@ExtendWith(MockitoExtension.class)
class BannerServiceTest {

    private static final ZoneId BISHKEK = ZoneId.of("Asia/Bishkek");
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-25T12:00:00+06:00");

    @Mock
    BannerRepository bannerRepository;

    BannerService bannerService;

    @BeforeEach
    void setUp() {
        bannerService = new BannerService(bannerRepository, Clock.fixed(NOW.toInstant(), BISHKEK));
    }

    @Test
    void findActiveKeepsOnlyBannersActiveNowInRepositoryOrder() {
        when(bannerRepository.findAllByOrderBySortOrderAscIdAsc()).thenReturn(List.of(
                banner(1L, null, null),                                 // без периода — виден всегда
                banner(2L, NOW.plusMinutes(1), null),                   // ещё не начался
                banner(3L, NOW.minusDays(1), NOW.plusDays(1)),           // идёт сейчас
                banner(4L, NOW.minusDays(2), NOW.minusMinutes(1)),       // уже закончился
                banner(5L, null, NOW.plusHours(1)),                      // только конец, ещё не наступил
                banner(6L, NOW.minusHours(1), null)));                   // только начало, уже наступило

        assertThat(bannerService.findActive()).extracting(BannerResponse::id).containsExactly(1L, 3L, 5L, 6L);
    }

    @Test
    void bannerIsVisibleFromStartInclusiveUntilEndExclusive() {
        assertThat(BannerService.isActiveAt(banner(1L, NOW, null), NOW)).isTrue();
        assertThat(BannerService.isActiveAt(banner(1L, NOW.plusNanos(1), null), NOW)).isFalse();
        assertThat(BannerService.isActiveAt(banner(1L, null, NOW), NOW)).isFalse();
        assertThat(BannerService.isActiveAt(banner(1L, null, NOW.plusNanos(1)), NOW)).isTrue();
    }

    @Test
    void activeCheckComparesMomentsNotLocalTimes() {
        // 06:30 UTC = 12:30 по Бишкеку: начало уже прошло, хотя «06:30» меньше «12:00» только на вид
        OffsetDateTime startInUtc = OffsetDateTime.parse("2026-12-25T05:30:00Z");
        OffsetDateTime endInUtc = OffsetDateTime.parse("2026-12-25T06:30:00Z");

        assertThat(BannerService.isActiveAt(banner(1L, startInUtc, endInUtc), NOW)).isTrue();
    }

    @Test
    void findAllReturnsEveryBannerIncludingInactive() {
        when(bannerRepository.findAllByOrderBySortOrderAscIdAsc()).thenReturn(List.of(
                banner(1L, NOW.minusDays(2), NOW.minusDays(1)), banner(2L, NOW.plusDays(1), null)));

        assertThat(bannerService.findAll()).extracting(BannerResponse::id).containsExactly(1L, 2L);
    }

    @Test
    void createCopiesAllFieldsAndReturnsTimesInBishkek() {
        when(bannerRepository.save(any(Banner.class))).thenAnswer(call -> withId(call.getArgument(0), 7L));
        BannerRequest request = new BannerRequest(new LocalizedText("Жаңы жыл", "Новый год"),
                "https://example.com/ny.jpg", "/v/kese",
                OffsetDateTime.parse("2026-12-24T18:00:00Z"), OffsetDateTime.parse("2027-01-02T00:00:00+06:00"), 3);

        BannerResponse response = bannerService.create(request);

        assertThat(response.id()).isEqualTo(7L);
        assertThat(response.title()).isEqualTo(new LocalizedText("Жаңы жыл", "Новый год"));
        assertThat(response.imageUrl()).isEqualTo("https://example.com/ny.jpg");
        assertThat(response.link()).isEqualTo("/v/kese");
        // 18:00 UTC = 00:00 следующего дня по Бишкеку: момент тот же, пояс — +06:00
        assertThat(response.startsAt()).isEqualTo(OffsetDateTime.parse("2026-12-25T00:00:00+06:00"));
        assertThat(response.startsAt().getOffset()).isEqualTo(ZoneOffset.ofHours(6));
        assertThat(response.endsAt()).isEqualTo(OffsetDateTime.parse("2027-01-02T00:00:00+06:00"));
        assertThat(response.sortOrder()).isEqualTo(3);
    }

    @Test
    void createWithoutPeriodKeepsBothBoundsEmpty() {
        when(bannerRepository.save(any(Banner.class))).thenAnswer(call -> withId(call.getArgument(0), 8L));

        BannerResponse response = bannerService.create(request(null, null));

        assertThat(response.startsAt()).isNull();
        assertThat(response.endsAt()).isNull();
        assertThat(response.link()).isNull();
    }

    @Test
    void updateChangesExistingBanner() {
        Banner banner = banner(5L, null, null);
        when(bannerRepository.findById(5L)).thenReturn(Optional.of(banner));

        BannerResponse response = bannerService.update(5L, new BannerRequest(new LocalizedText("Акция", "Акция"),
                "https://example.com/new.jpg", null, NOW, NOW.plusDays(7), 1));

        assertThat(banner.getImageUrl()).isEqualTo("https://example.com/new.jpg");
        assertThat(banner.getEndsAt()).isEqualTo(NOW.plusDays(7));
        assertThat(response.sortOrder()).isEqualTo(1);
    }

    @Test
    void missingBannerIs404OnGetUpdateAndDelete() {
        when(bannerRepository.findById(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> bannerService.findById(9L))
                .isInstanceOf(NotFoundException.class).hasMessage("Баннер с id 9 не найден");
        assertThatThrownBy(() -> bannerService.update(9L, request(null, null)))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> bannerService.delete(9L))
                .isInstanceOf(NotFoundException.class);
        verify(bannerRepository, never()).delete(any());
    }

    @Test
    void deleteRemovesFoundBanner() {
        Banner banner = banner(4L, null, null);
        when(bannerRepository.findById(4L)).thenReturn(Optional.of(banner));

        bannerService.delete(4L);

        verify(bannerRepository).delete(banner);
    }

    private static BannerRequest request(OffsetDateTime startsAt, OffsetDateTime endsAt) {
        return new BannerRequest(new LocalizedText("Акция", "Акция"), "https://example.com/a.jpg", null,
                startsAt, endsAt, 0);
    }

    private static Banner banner(Long id, OffsetDateTime startsAt, OffsetDateTime endsAt) {
        Banner banner = new Banner();
        banner.setTitleKg("Акция " + id);
        banner.setTitleRu("Акция " + id);
        banner.setImageUrl("https://example.com/" + id + ".jpg");
        banner.setStartsAt(startsAt);
        banner.setEndsAt(endsAt);
        return withId(banner, id);
    }

    private static Banner withId(Banner banner, Long id) {
        // id выдаёт БД; в unit-тесте ставим его сами
        ReflectionTestUtils.setField(banner, "id", id);
        return banner;
    }
}
