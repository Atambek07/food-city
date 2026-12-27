package kg.foodcity.core.table;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import kg.foodcity.core.booking.ReservationStatus;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.hall.Hall;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.table.dto.TablePublicResponse;
import kg.foodcity.core.table.dto.TableRequest;
import kg.foodcity.core.table.dto.TableResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit-тест сервиса столов: генерация qrToken и уникальность номера внутри зала (BK-03, шаг 3).
 * Репозитории и генератор токена заменены mock-ами, поэтому токен в тестах предсказуемый.
 */
@ExtendWith(MockitoExtension.class)
class TableServiceTest {

    private static final String TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz012345";

    @Mock
    DiningTableRepository tableRepository;

    @Mock
    HallRepository hallRepository;

    @Mock
    QrTokenGenerator tokenGenerator;

    @Mock
    kg.foodcity.core.booking.ZoneRepository zoneRepository;

    @Mock
    kg.foodcity.core.booking.ReservationRepository reservationRepository;

    @org.mockito.Spy
    java.time.Clock clock = java.time.Clock.systemUTC();

    @InjectMocks
    TableService tableService;

    @Test
    void createGeneratesQrTokenOnServer() {
        when(hallRepository.existsById(1L)).thenReturn(true);
        when(tokenGenerator.generate()).thenReturn(TOKEN);
        when(tableRepository.save(any(DiningTable.class))).thenAnswer(call -> call.getArgument(0));

        TableResponse result = tableService.create(request(1L, "1-07", null));

        assertThat(result.qrToken()).isEqualTo(TOKEN).isNotEqualTo(result.number());
        assertThat(result.hallId()).isEqualTo(1L);
        assertThat(result.number()).isEqualTo("1-07");
        assertThat(result.capacity()).isEqualTo(4);
        assertThat(result.zoneId()).isNull();
        // active не пришёл в запросе → по умолчанию true
        assertThat(result.active()).isTrue();
    }

    @Test
    void createRejectsDuplicateNumberInSameHall() {
        when(hallRepository.existsById(1L)).thenReturn(true);
        when(tableRepository.existsByHallIdAndNumber(1L, "1-07")).thenReturn(true);

        assertThatThrownBy(() -> tableService.create(request(1L, "1-07", null)))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Стол с номером «1-07» уже есть в этом зале");
        verify(tableRepository, never()).save(any());
        verify(tokenGenerator, never()).generate();
    }

    @Test
    void sameNumberInAnotherHallIsAllowed() {
        when(hallRepository.existsById(2L)).thenReturn(true);
        when(tableRepository.existsByHallIdAndNumber(2L, "1-07")).thenReturn(false);
        when(tokenGenerator.generate()).thenReturn(TOKEN);
        when(tableRepository.save(any(DiningTable.class))).thenAnswer(call -> call.getArgument(0));

        TableResponse result = tableService.create(request(2L, "1-07", null));

        assertThat(result.hallId()).isEqualTo(2L);
    }

    @Test
    void createRejectsUnknownHallWith400() {
        when(hallRepository.existsById(99L)).thenReturn(false);

        assertThatThrownBy(() -> tableService.create(request(99L, "1-07", null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Зал с id 99 не найден");
        verify(tableRepository, never()).save(any());
    }

    @Test
    void updateKeepsQrTokenAndAppliesFields() {
        DiningTable table = table(1L, "1-07");
        when(tableRepository.findById(5L)).thenReturn(Optional.of(table));
        when(hallRepository.existsById(1L)).thenReturn(true);

        TableResponse result = tableService.update(5L, request(1L, "1-08", false));

        assertThat(result.number()).isEqualTo("1-08");
        assertThat(result.active()).isFalse();
        assertThat(result.qrToken()).isEqualTo(TOKEN);
        verify(tokenGenerator, never()).generate();
    }

    @Test
    void updateWithActiveTrueTurnsInactiveTableBackOn() {
        DiningTable table = table(1L, "1-07");
        table.setActive(false);
        when(tableRepository.findById(5L)).thenReturn(Optional.of(table));
        when(hallRepository.existsById(1L)).thenReturn(true);

        TableResponse result = tableService.update(5L, request(1L, "1-07", true));

        assertThat(result.active()).isTrue();
    }

    @Test
    void updateRejectsMoveToAnotherHallWhileTableHasActiveReservation() {
        DiningTable table = table(1L, "1-07");
        when(tableRepository.findById(5L)).thenReturn(Optional.of(table));
        when(hallRepository.existsById(2L)).thenReturn(true);
        when(reservationRepository.existsByTableIdAndStatusIn(5L, ReservationStatus.ACTIVE)).thenReturn(true);

        assertThatThrownBy(() -> tableService.update(5L, request(2L, "1-07", null)))
                .isInstanceOf(ConflictException.class)
                .hasMessage("У стола есть активные брони: зал и зону сейчас менять нельзя");
        assertThat(table.getHallId()).isEqualTo(1L);
    }

    @Test
    void updateRejectsNumberOfAnotherTableInSameHall() {
        when(tableRepository.findById(5L)).thenReturn(Optional.of(table(1L, "1-07")));
        when(hallRepository.existsById(1L)).thenReturn(true);
        when(tableRepository.existsByHallIdAndNumberAndIdNot(1L, "1-08", 5L)).thenReturn(true);

        assertThatThrownBy(() -> tableService.update(5L, request(1L, "1-08", null)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void updateThrowsNotFoundForUnknownId() {
        when(tableRepository.findById(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> tableService.update(5L, request(1L, "1-07", null)))
                .isInstanceOf(NotFoundException.class);
        verify(tableRepository, never()).existsByHallIdAndNumberAndIdNot(anyLong(), anyString(), anyLong());
    }

    @Test
    void findAllFiltersByHallWhenGiven() {
        when(tableRepository.findAllByHallIdOrderByNumberAsc(1L)).thenReturn(List.of(table(1L, "1-01")));
        when(tableRepository.findAllByOrderByHallIdAscNumberAsc())
                .thenReturn(List.of(table(1L, "1-01"), table(2L, "2-01")));

        assertThat(tableService.findAll(1L)).extracting(TableResponse::number).containsExactly("1-01");
        assertThat(tableService.findAll(null)).hasSize(2);
    }

    @Test
    void findByQrTokenReturnsTableWithHallWithoutToken() {
        when(tableRepository.findByQrToken(TOKEN)).thenReturn(Optional.of(table(1L, "1-07")));
        Hall hall = new Hall();
        hall.setNameKg("1-кабат");
        hall.setNameRu("1 этаж");
        hall.setFloor((short) 1);
        when(hallRepository.findById(1L)).thenReturn(Optional.of(hall));

        TablePublicResponse result = tableService.findByQrToken(TOKEN);

        assertThat(result.number()).isEqualTo("1-07");
        assertThat(result.hall().name().ru()).isEqualTo("1 этаж");
        assertThat(result.hall().floor()).isEqualTo((short) 1);
    }

    @Test
    void inactiveTableByQrTokenIsNotFoundWithSameText() {
        DiningTable inactive = table(1L, "1-07");
        inactive.setActive(false);
        when(tableRepository.findByQrToken(TOKEN)).thenReturn(Optional.of(inactive));

        assertThatThrownBy(() -> tableService.findByQrToken(TOKEN))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Стол не найден: проверьте QR-код");
    }

    @Test
    void unknownQrTokenThrowsNotFoundWithoutEchoingToken() {
        when(tableRepository.findByQrToken("nope")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> tableService.findByQrToken("nope"))
                .isInstanceOf(NotFoundException.class)
                .hasMessageNotContaining("nope");
    }

    @Test
    void findByIdAndDeleteThrowNotFoundForUnknownId() {
        when(tableRepository.findById(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> tableService.findById(5L)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> tableService.delete(5L)).isInstanceOf(NotFoundException.class);
        verify(tableRepository, never()).delete(any());
    }

    @Test
    void deleteRemovesTable() {
        DiningTable table = table(1L, "1-07");
        when(tableRepository.findById(5L)).thenReturn(Optional.of(table));

        tableService.delete(5L);

        verify(tableRepository).delete(table);
    }

    @Test
    void deleteRejectsTableWithReservations() {
        when(tableRepository.findById(5L)).thenReturn(Optional.of(table(1L, "1-07")));
        when(reservationRepository.existsByTableId(5L)).thenReturn(true);

        assertThatThrownBy(() -> tableService.delete(5L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("У стола есть брони: выключите его (active = false) вместо удаления");
        verify(tableRepository, never()).delete(any());
    }

    private static DiningTable table(Long hallId, String number) {
        DiningTable table = new DiningTable();
        table.setHallId(hallId);
        table.setNumber(number);
        table.setCapacity(4);
        table.setQrToken(TOKEN);
        return table;
    }

    private static TableRequest request(Long hallId, String number, Boolean active) {
        return new TableRequest(hallId, number, 4, false, null, active, null, null, null, null, null, null, null, null);
    }
}
