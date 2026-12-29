package kg.foodcity.core.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import kg.foodcity.core.table.DiningTable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;

/** Касса: брони на день, подтвердить → пришли, отмена с причиной, неявка вручную, роли CASHIER/ADMIN. */
@WithMockUser(roles = "CASHIER")
class CashierReservationApiTest extends BookingTestBase {

    private static final String URL = "/api/cashier/reservations";

    DiningTable t1;
    DiningTable t2;

    @BeforeEach
    void tables() {
        t1 = saveTable(hallId, "2-01", 4, null);
        t2 = saveTable(hallId, "2-02", 4, null);
    }

    @Test
    void dayListConfirmSeatAndNotifications() throws Exception {
        Reservation evening = saveReservation(t1.getId(), null, tomorrowAt(19), tomorrowAt(21),
                ReservationStatus.PENDING, "+996555123442");
        saveReservation(t2.getId(), null, tomorrowAt(12), tomorrowAt(14), ReservationStatus.PENDING, "+996555000002");
        saveReservation(t2.getId(), null, tomorrowAt(12).plusDays(1), tomorrowAt(14).plusDays(1),
                ReservationStatus.PENDING, "+996555000003");

        mvc.perform(get(URL).param("date", TOMORROW.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].startsAt", contains(TOMORROW + "T12:00:00+06:00",
                        TOMORROW + "T19:00:00+06:00")))
                // кассиру телефон полностью — он звонит гостю
                .andExpect(jsonPath("$[1].phone").value("+996555123442"));

        mvc.perform(post(URL + "/{id}/seat", evening.getId())).andExpect(status().isConflict());
        mvc.perform(post(URL + "/{id}/confirm", evening.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        verify(orderClient, timeout(2000)).notify(argThat(n -> n.event().equals("CONFIRMED")
                && n.reservationToken().equals(evening.getPublicToken()) && n.lang().equals("ru")));
        mvc.perform(post(URL + "/{id}/confirm", evening.getId())).andExpect(status().isConflict());
        mvc.perform(post(URL + "/{id}/seat", evening.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SEATED"));
        mvc.perform(post(URL + "/{id}/confirm", 999_999)).andExpect(status().isNotFound());
    }

    @Test
    void dayListShowsTableNumberAndZoneName() throws Exception {
        Zone banquet = saveZone(hallId, 20);
        saveReservation(t1.getId(), null, tomorrowAt(12), tomorrowAt(14), ReservationStatus.PENDING, "+996555000004");
        Reservation zoned = saveReservation(null, banquet.getId(), tomorrowAt(19), tomorrowAt(21),
                ReservationStatus.PENDING, "+996555000005");

        mvc.perform(get(URL).param("date", TOMORROW.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tableNumber").value("2-01"))
                .andExpect(jsonPath("$[0].zoneName").doesNotExist())
                .andExpect(jsonPath("$[1].tableNumber").doesNotExist())
                .andExpect(jsonPath("$[1].zoneName.ru").value("Банкет"));
        // и в ответе на действие — тот же номер, без второго запроса со стороны кассы
        mvc.perform(post(URL + "/{id}/confirm", zoned.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zoneName.kg").value("Банкет"));
    }

    @Test
    void cancelNeedsReasonAndCancelsPreorder() throws Exception {
        Reservation r = saveReservation(t1.getId(), null, tomorrowAt(19), tomorrowAt(21),
                ReservationStatus.CONFIRMED, "+996555000001");
        r.setPreorderOrderId(5012L);
        reservationRepository.save(r);

        mvc.perform(post(URL + "/{id}/cancel", r.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \" \"}")).andExpect(status().isBadRequest());
        mvc.perform(post(URL + "/{id}/cancel", r.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Банкет на весь этаж\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelReason").value("Банкет на весь этаж"));
        verify(orderClient, timeout(2000)).cancelPreorder(eq(5012L), eq(r.getId()), eq("Банкет на весь этаж"));
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(2)).until(() ->
                !reservationRepository.findById(r.getId()).orElseThrow().isPreorderCancelPending());
        verify(orderClient, timeout(2000)).notify(argThat(n -> n.event().equals("STATUS_CHANGED")
                && n.reservationStatus().equals("CANCELLED")));
    }

    /** M3: order недоступен — отмена предзаказа остаётся флагом и повторяется планировщиком. */
    @Test
    void preorderCancelIsRetriedByScheduler() throws Exception {
        Reservation r = saveReservation(t1.getId(), null, tomorrowAt(19), tomorrowAt(21),
                ReservationStatus.CONFIRMED, "+996555000001");
        r.setPreorderOrderId(5020L);
        reservationRepository.save(r);
        org.mockito.Mockito.doThrow(new kg.foodcity.core.common.error.ServiceUnavailableException("нет"))
                .when(orderClient).cancelPreorder(any(), any(), any());

        mvc.perform(post(URL + "/{id}/cancel", r.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Нет мест\"}")).andExpect(status().isOk());
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(2)).until(() ->
                reservationRepository.findById(r.getId()).orElseThrow().getPreorderCancelAttempts() == 1);
        assertThat(reservationRepository.findById(r.getId()).orElseThrow().isPreorderCancelPending()).isTrue();

        org.mockito.Mockito.doNothing().when(orderClient).cancelPreorder(any(), any(), any());
        scheduler.run();
        assertThat(reservationRepository.findById(r.getId()).orElseThrow().isPreorderCancelPending()).isFalse();
    }

    @org.springframework.beans.factory.annotation.Autowired
    BookingScheduler scheduler;

    /** M4: отмена кассой — решение заведения, депозит возвращается даже позже срока ⚠. */
    @Test
    void staffCancelAlwaysRefundsDeposit() throws Exception {
        OffsetDateTime start = OffsetDateTime.now().plusHours(3);
        Reservation r = saveReservation(t1.getId(), null, start, start.plusHours(2), ReservationStatus.PENDING,
                "+996555000001");
        r.setDepositAmount(new java.math.BigDecimal("4000.00"));
        r.setDepositPaymentId(601L);
        r.setDepositPaidAt(OffsetDateTime.now());
        reservationRepository.save(r);

        mvc.perform(post(URL + "/{id}/cancel", r.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Зал закрыт\"}"))
                .andExpect(jsonPath("$.deposit.status").value("REFUNDED"));
        verify(orderClient).refundDeposit(601L);
    }

    /** H4: отмена кассой до оплаты депозита — неоплаченный платёж закрывается в order. */
    @Test
    void staffCancelOfAwaitingDepositVoidsPayment() throws Exception {
        Reservation r = saveReservation(t1.getId(), null, tomorrowAt(19), tomorrowAt(21),
                ReservationStatus.AWAITING_DEPOSIT, "+996555000001");
        r.setDepositAmount(new java.math.BigDecimal("4000.00"));
        r.setDepositPaymentId(602L);
        reservationRepository.save(r);
        mvc.perform(post(URL + "/{id}/cancel", r.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Нет мест\"}")).andExpect(status().isOk());
        verify(orderClient).cancelDeposit(602L);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanMarkNoShowOnlyAfterStart() throws Exception {
        Reservation future = saveReservation(t1.getId(), null, tomorrowAt(19), tomorrowAt(21),
                ReservationStatus.CONFIRMED, "+996555000001");
        Reservation started = saveReservation(t2.getId(), null, OffsetDateTime.now().minusMinutes(5),
                OffsetDateTime.now().plusHours(2), ReservationStatus.CONFIRMED, "+996555000002");

        mvc.perform(post(URL + "/{id}/no-show", future.getId())).andExpect(status().isConflict());
        mvc.perform(post(URL + "/{id}/no-show", started.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_SHOW"));
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerIsForbidden() throws Exception {
        mvc.perform(get(URL).param("date", TOMORROW.toString())).andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(get(URL).param("date", TOMORROW.toString())).andExpect(status().isUnauthorized());
    }
}
