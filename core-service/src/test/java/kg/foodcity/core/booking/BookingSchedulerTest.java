package kg.foodcity.core.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import kg.foodcity.core.common.error.ServiceUnavailableException;
import kg.foodcity.core.table.DiningTable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Планировщик: истёкший депозит, снятие неподтверждённой PENDING за 1 ч, NO_SHOW, COMPLETED, напоминание. */
class BookingSchedulerTest extends BookingTestBase {

    @Autowired
    BookingScheduler scheduler;

    @Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbc;

    DiningTable t1;
    DiningTable t2;
    DiningTable t3;
    OffsetDateTime now;

    @BeforeEach
    void tables() {
        t1 = saveTable(hallId, "2-01", 4, null);
        t2 = saveTable(hallId, "2-02", 4, null);
        t3 = saveTable(hallId, "2-03", 4, null);
        now = OffsetDateTime.now();
    }

    @Test
    void timeDrivenTransitions() {
        // депозит ждут дольше pay_timeout (30 мин ⚠) → CANCELLED; свежая заявка остаётся
        Reservation unpaid = save(t1, now.plusDays(2), ReservationStatus.AWAITING_DEPOSIT, "+996555000001");
        // created_at не обновляется через entity (updatable = false) — двигаем SQL
        jdbc.update("update reservation set created_at = ? where id = ?", now.minusMinutes(31), unpaid.getId());
        Reservation fresh = save(t2, now.plusDays(2), ReservationStatus.AWAITING_DEPOSIT, "+996555000002");
        // PENDING за 30 мин до начала (меньше 1 ч) с оплаченным депозитом → CANCELLED и возврат (decisions №27)
        Reservation pending = save(t3, now.plusMinutes(30), ReservationStatus.PENDING, "+996555000003");
        pending.setDepositAmount(new BigDecimal("4000.00"));
        pending.setDepositPaymentId(701L);
        pending.setDepositPaidAt(now.minusDays(1));
        reservationRepository.save(pending);
        // CONFIRMED, началась 31 мин назад (no_show_after 30 мин ⚠) → NO_SHOW, депозит не возвращается
        Reservation late = save(t1, now.minusMinutes(31), ReservationStatus.CONFIRMED, "+996555000004");
        // SEATED, время вышло → COMPLETED
        Reservation seated = save(t2, now.minusHours(3), ReservationStatus.SEATED, "+996555000005");
        // CONFIRMED через 40 мин → напоминание один раз
        Reservation soon = save(saveTable(hallId, "2-04", 4, null), now.plusMinutes(40), ReservationStatus.CONFIRMED, "+996555000006");

        scheduler.run();
        scheduler.run();

        assertThat(status(unpaid)).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(reload(unpaid).getCancelReason()).isEqualTo("Депозит не оплачен вовремя");
        assertThat(status(fresh)).isEqualTo(ReservationStatus.AWAITING_DEPOSIT);
        assertThat(status(pending)).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(reload(pending).getDepositRefundedAt()).isNotNull();
        verify(orderClient).refundDeposit(701L);
        assertThat(status(late)).isEqualTo(ReservationStatus.NO_SHOW);
        assertThat(status(seated)).isEqualTo(ReservationStatus.COMPLETED);
        assertThat(reload(soon).getRemindedAt()).isNotNull();
        verify(orderClient, org.mockito.Mockito.times(1)).notify(argThat(n -> n.event().equals("REMINDER")));
    }

    @Test
    void oneFailureDoesNotStopOthers() {
        Reservation a = save(t1, now.plusMinutes(30), ReservationStatus.PENDING, "+996555000001");
        a.setDepositAmount(new BigDecimal("4000.00"));
        a.setDepositPaymentId(801L);
        a.setDepositPaidAt(now.minusDays(1));
        reservationRepository.save(a);
        Reservation b = save(t2, now.plusMinutes(20), ReservationStatus.PENDING, "+996555000002");
        doThrow(new ServiceUnavailableException("нет")).when(orderClient).refundDeposit(801L);

        scheduler.run();

        // возврат не прошёл — бронь ждёт следующего запуска, остальные обработаны
        assertThat(status(a)).isEqualTo(ReservationStatus.PENDING);
        assertThat(status(b)).isEqualTo(ReservationStatus.CANCELLED);
        verify(orderClient, never()).cancelPreorder(any(), any());
    }

    private Reservation save(DiningTable table, OffsetDateTime start, ReservationStatus status, String phone) {
        return saveReservation(table.getId(), null, start, start.plusHours(2), status, phone);
    }

    private Reservation reload(Reservation r) {
        return reservationRepository.findById(r.getId()).orElseThrow();
    }

    private ReservationStatus status(Reservation r) {
        return reload(r).getStatus();
    }
}
