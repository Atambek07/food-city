package kg.foodcity.core.hall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.hall.dto.HallRequest;
import kg.foodcity.core.hall.dto.HallResponse;
import kg.foodcity.core.table.DiningTableRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Unit-тест сервиса залов: без Spring и без БД, репозитории заменены mock-ами. */
@ExtendWith(MockitoExtension.class)
class HallServiceTest {

    @Mock
    HallRepository hallRepository;

    @Mock
    DiningTableRepository tableRepository;

    @Mock
    AppUserRepository userRepository;

    @Mock
    kg.foodcity.core.booking.ZoneRepository zoneRepository;

    @InjectMocks
    HallService hallService;

    @Test
    void findAllMapsEntitiesToDtoInRepositoryOrder() {
        when(hallRepository.findAllByOrderByFloorAscIdAsc()).thenReturn(List.of(hall(1), hall(2)));

        List<HallResponse> result = hallService.findAll();

        assertThat(result).extracting(HallResponse::floor).containsExactly((short) 1, (short) 2);
        assertThat(result.get(0).name()).isEqualTo(new LocalizedText("1-кабат", "1 этаж"));
    }

    @Test
    void createSavesAllFieldsFromRequest() {
        when(hallRepository.save(any(Hall.class))).thenAnswer(call -> call.getArgument(0));

        HallResponse result = hallService.create(request(2, true));

        assertThat(result.name().kg()).isEqualTo("2-кабат");
        assertThat(result.name().ru()).isEqualTo("2 этаж");
        assertThat(result.floor()).isEqualTo((short) 2);
        assertThat(result.bookable()).isTrue();
    }

    @Test
    void updateChangesFields() {
        when(hallRepository.findById(1L)).thenReturn(Optional.of(hall(1)));

        HallResponse result = hallService.update(1L, request(3, true));

        assertThat(result.floor()).isEqualTo((short) 3);
        assertThat(result.bookable()).isTrue();
    }

    @Test
    void findByIdAndUpdateThrowNotFoundForUnknownId() {
        when(hallRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> hallService.findById(99L))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("99");
        assertThatThrownBy(() -> hallService.update(99L, request(1, false)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void deleteRemovesEmptyHall() {
        Hall hall = hall(1);
        when(hallRepository.findById(1L)).thenReturn(Optional.of(hall));

        hallService.delete(1L);

        verify(hallRepository).delete(hall);
    }

    @Test
    void deleteRejectsHallWithTables() {
        when(hallRepository.findById(1L)).thenReturn(Optional.of(hall(1)));
        when(tableRepository.existsByHallId(1L)).thenReturn(true);

        assertThatThrownBy(() -> hallService.delete(1L))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("столы");
        verify(hallRepository, never()).delete(any());
    }

    @Test
    void deleteRejectsHallWithZones() {
        when(hallRepository.findById(1L)).thenReturn(Optional.of(hall(1)));
        when(zoneRepository.existsByHallId(1L)).thenReturn(true);

        assertThatThrownBy(() -> hallService.delete(1L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("В зале есть зоны, сначала удалите их");
        verify(hallRepository, never()).delete(any());
    }

    @Test
    void deleteRejectsHallWithWaiters() {
        when(hallRepository.findById(1L)).thenReturn(Optional.of(hall(1)));
        when(userRepository.existsByHallId(1L)).thenReturn(true);

        assertThatThrownBy(() -> hallService.delete(1L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("К залу привязаны официанты, сначала переведите их в другой зал");
        verify(hallRepository, never()).delete(any());
    }

    @Test
    void deleteThrowsNotFoundForUnknownId() {
        when(hallRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> hallService.delete(99L)).isInstanceOf(NotFoundException.class);
    }

    private static Hall hall(int floor) {
        Hall hall = new Hall();
        hall.setNameKg(floor + "-кабат");
        hall.setNameRu(floor + " этаж");
        hall.setFloor((short) floor);
        return hall;
    }

    private static HallRequest request(int floor, boolean bookable) {
        return new HallRequest(new LocalizedText(floor + "-кабат", floor + " этаж"), (short) floor, bookable);
    }
}
