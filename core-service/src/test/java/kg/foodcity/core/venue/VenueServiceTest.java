package kg.foodcity.core.venue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.venue.dto.VenueRequest;
import kg.foodcity.core.venue.dto.VenueResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit-тест сервиса: без Spring и без БД, репозиторий заменён mock-ом. Проверяем только правила сервиса.
 * Имена тестов читаются как правило: «что делаем → что ожидаем».
 */
@ExtendWith(MockitoExtension.class)
class VenueServiceTest {

    @Mock
    VenueRepository venueRepository;

    @InjectMocks
    VenueService venueService;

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
    void createSavesAllFieldsFromRequest() {
        when(venueRepository.existsBySlug("kese")).thenReturn(false);
        when(venueRepository.save(any(Venue.class))).thenAnswer(call -> call.getArgument(0));

        VenueResponse result = venueService.create(request("kese"));

        assertThat(result.slug()).isEqualTo("kese");
        assertThat(result.name().ru()).isEqualTo("Чайкана");
        assertThat(result.description().kg()).isEqualTo("Сүрөттөмө");
        assertThat(result.paused()).isTrue();
        assertThat(result.sortOrder()).isEqualTo(3);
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

    @Test
    void deleteRemovesExistingVenue() {
        Venue venue = venue("kese");
        when(venueRepository.findById(1L)).thenReturn(Optional.of(venue));

        venueService.delete(1L);

        verify(venueRepository).delete(venue);
    }

    @Test
    void deleteThrowsNotFoundForUnknownId() {
        when(venueRepository.findById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> venueService.delete(1L)).isInstanceOf(NotFoundException.class);
        verify(venueRepository, never()).delete(any());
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
