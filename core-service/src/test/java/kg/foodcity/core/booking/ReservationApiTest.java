package kg.foodcity.core.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kg.foodcity.core.booking.client.OrderClient;
import kg.foodcity.core.common.error.ServiceUnavailableException;
import kg.foodcity.core.table.DiningTable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Бронь гостя: заявка, депозит по настройкам, предзаказ, ссылка с маской телефона, лимит на телефон, гонка двух
 * заявок на настоящем PostgreSQL (EXCLUDE), сообщение order об оплате депозита.
 */
class ReservationApiTest extends BookingTestBase {

    DiningTable table;
    DiningTable big;
    @org.springframework.beans.factory.annotation.Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void bufferIsStoredAndBlocksAdjacentBookingAndSelection() throws Exception {
        jdbc.update("update setting set value='15' where key='booking.buffer'");
        try {
            create(table.getId(), null, 2, "+996555000001").andExpect(status().isCreated());
            mvc.perform(get("/api/booking/availability").param("date", TOMORROW.toString())
                    .param("time", "17:00").param("guests", "2"))
                    .andExpect(jsonPath("$.tables", hasSize(1)));
        } finally {
            jdbc.update("update setting set value='0' where key='booking.buffer'");
        }
        mvc.perform(get("/api/booking/availability").param("date", TOMORROW.toString())
                .param("time", "21:00").param("guests", "2"))
                .andExpect(jsonPath("$.tables", hasSize(1)));
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                .content(json(table.getId(), null, 2, "+996555000002", "\"consent\": true")
                        .replace("19:00", "21:00"))).andExpect(status().isConflict());
    }


    @BeforeEach
    void tables() {
        table = saveTable(hallId, "2-01", 4, null);
        big = saveTable(hallId, "2-10", 12, null);
        when(orderClient.createDeposit(any(), any(), any())).thenReturn(9001L);
    }

    @Test
    void smallTableBookingIsPendingWithoutDepositAndPhoneMasked() throws Exception {
        String body = create(table.getId(), null, 4, "+996555123442")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.publicToken").value(matchesPattern("[A-Za-z0-9_-]{32}")))
                .andExpect(jsonPath("$.tableId").value(table.getId()))
                .andExpect(jsonPath("$.hallId").value(hallId))
                .andExpect(jsonPath("$.startsAt").value(TOMORROW + "T19:00:00+06:00"))
                .andExpect(jsonPath("$.endsAt").value(TOMORROW + "T21:00:00+06:00"))
                .andExpect(jsonPath("$.phone").value("+996 *** ** 42"))
                .andExpect(jsonPath("$.deposit").isEmpty())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.publicToken");

        mvc.perform(get("/api/reservations/{token}", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("+996 *** ** 42"))
                .andExpect(jsonPath("$.name").value("Айгерим"));
        mvc.perform(get("/api/reservations/{token}", "x".repeat(32))).andExpect(status().isNotFound());
        mvc.perform(get("/api/reservations/{token}/telegram-link", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("https://t.me/foodcity_test_bot?start=r_" + token));
        mvc.perform(get("/api/reservations/{token}/telegram-link", "x".repeat(32))).andExpect(status().isNotFound());
        verify(orderClient, never()).createDeposit(any(), any(), any());
    }

    @Test
    void depositFromSettingsForManyGuestsAndForZone() throws Exception {
        // 8 гостей ⚠ × 500.00 ⚠ (настройки по умолчанию)
        create(big.getId(), null, 8, "+996555000001")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AWAITING_DEPOSIT"))
                .andExpect(jsonPath("$.deposit.amount").value("4000.00"))
                .andExpect(jsonPath("$.deposit.paymentId").value(9001))
                .andExpect(jsonPath("$.deposit.status").value("UNPAID"));
        verify(orderClient).createDeposit(any(), eq(new BigDecimal("4000.00")),
                eq(reservationRepository.findAll().getFirst().getPublicToken()));

        Zone zone = saveZone(hallId, 20);
        create(null, zone.getId(), 2, "+996555000002")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.zoneId").value(zone.getId()))
                .andExpect(jsonPath("$.status").value("AWAITING_DEPOSIT"))
                .andExpect(jsonPath("$.deposit.amount").value("1000.00"));
    }

    @Test
    void validation() throws Exception {
        Zone zone = saveZone(hallId, 20);
        create(table.getId(), zone.getId(), 2, "+996555000001").andExpect(status().isBadRequest());
        create(null, null, 2, "+996555000001").andExpect(status().isBadRequest());
        create(table.getId(), null, 5, "+996555000001").andExpect(status().isBadRequest());   // стол на 4
        create(table.getId(), null, 2, "0555").andExpect(status().isBadRequest());
        // L2: время — до минут
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content(json(table.getId(),
                null, 2, "+996555000001", "\"consent\": true").replace("\"19:00\"", "\"19:00:30\"")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content(json(table.getId(),
                null, 2, "+996555000001", "\"consent\": false"))).andExpect(status().isBadRequest());
        assertThat(reservationRepository.count()).isZero();
    }

    @Test
    void atMostTwoActiveReservationsPerPhone() throws Exception {
        DiningTable third = saveTable(hallId, "2-03", 4, null);
        create(table.getId(), null, 2, "+996555777777").andExpect(status().isCreated());
        create(big.getId(), null, 2, "+996555777777").andExpect(status().isCreated());
        create(third.getId(), null, 2, "+996555777777")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/conflict"))
                .andExpect(jsonPath("$.detail").value(matchesPattern(".*2 активные брони.*")));
        // отменённая бронь в лимит не входит
        String token = reservationRepository.findAll().getFirst().getPublicToken();
        mvc.perform(post("/api/reservations/{token}/cancel", token)).andExpect(status().isOk());
        create(third.getId(), null, 2, "+996555777777").andExpect(status().isCreated());
    }

    /** Критерий AT-10: две одновременные заявки на один стол — одна 201, вторая 409 (EXCLUDE в PostgreSQL). */
    @Test
    void parallelBookingsOfOneTableGiveOne201AndOne409() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<Integer>> results = new ArrayList<>();
        for (String phone : List.of("+996555000011", "+996555000022")) {
            Callable<Integer> call = () -> {
                start.await();
                return create(table.getId(), null, 2, phone).andReturn().getResponse().getStatus();
            };
            results.add(pool.submit(call));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : results) {
            statuses.add(f.get());
        }
        pool.shutdown();

        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        assertThat(reservationRepository.count()).isEqualTo(1);
    }

    @Test
    void overlapIsConflictButBackToBackIsFine() throws Exception {
        create(table.getId(), null, 2, "+996555000001").andExpect(status().isCreated());   // 19–21
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(json(table.getId(), null, 2, "+996555000002", "\"consent\": true")
                                .replace("\"19:00\"", "\"20:00\"")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/place-taken"));
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(json(table.getId(), null, 2, "+996555000002", "\"consent\": true")
                                .replace("\"19:00\"", "\"21:00\"")))
                .andExpect(status().isCreated());
    }

    @Test
    void zoneAndItsTablesExcludeEachOther() throws Exception {
        Zone zone = saveZone(hallId, 20);
        DiningTable inZone = saveTable(hallId, "2-20", 4, zone.getId());
        create(inZone.getId(), null, 2, "+996555000001").andExpect(status().isCreated());
        create(null, zone.getId(), 10, "+996555000002").andExpect(status().isConflict());

        reservationRepository.deleteAll();
        create(null, zone.getId(), 10, "+996555000002").andExpect(status().isCreated());
        create(inZone.getId(), null, 2, "+996555000001").andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/place-taken"));
    }

    /** H1: order недоступен после вставки → компенсация: бронь отменена, место свободно, гостю 503. */
    @Test
    void orderDownCancelsReservation() throws Exception {
        when(orderClient.createDeposit(any(), any(), any())).thenThrow(new ServiceUnavailableException("нет"));
        create(big.getId(), null, 8, "+996555000001").andExpect(status().isServiceUnavailable());
        Reservation r = reservationRepository.findAll().getFirst();
        assertThat(r.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(r.getCancelReason()).isEqualTo("Сервис заказов недоступен");
        verify(orderClient, never()).cancelDeposit(any());
        org.mockito.Mockito.reset(orderClient);
        when(orderClient.createDeposit(any(), any(), any())).thenReturn(9002L);
        create(big.getId(), null, 8, "+996555000002").andExpect(status().isCreated());
    }

    /** M8: депозит создан, предзаказ упал → бронь отменена, неоплаченный платёж закрыт в order (H4). */
    @Test
    void preorderFailureVoidsCreatedDeposit() throws Exception {
        when(orderClient.createPreorder(any())).thenThrow(new ServiceUnavailableException("нет"));
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(json(big.getId(), null, 8, "+996555000001", """
                                "consent": true,
                                "preorder": {"paymentMethod": "ONLINE", "items": [{"dishId": 101, "qty": 1}]}""")))
                .andExpect(status().isServiceUnavailable());
        verify(orderClient).cancelDeposit(9001L);
        Reservation r = reservationRepository.findAll().getFirst();
        assertThat(r.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(r.getDepositPaymentId()).isEqualTo(9001L);
        assertThat(r.getDepositAction()).isNull();
        // M2: ответ preorder мог потеряться — предзаказ отменяется по id брони
        verify(orderClient, org.mockito.Mockito.timeout(2000))
                .cancelPreorderByReservation(r.getId(), "Сервис заказов недоступен");
    }

    @org.springframework.beans.factory.annotation.Autowired
    ReservationTx reservationTx;

    /** M1: компенсация уже отменённой брони всё равно закрывает созданный платёж. */
    @Test
    void compensationOfCancelledBookingStillVoidsPayment() {
        Reservation r = saveReservation(big.getId(), null, tomorrowAt(19), tomorrowAt(21),
                ReservationStatus.CANCELLED, "+996555000001");
        reservationTx.compensate(r.getId(), 9005L, "Сервис заказов недоступен", false);
        Reservation after = reservationRepository.findById(r.getId()).orElseThrow();
        assertThat(after.getDepositPaymentId()).isEqualTo(9005L);
        assertThat(after.getDepositAction()).isEqualTo(Reservation.DepositAction.VOID);
    }

    @Test
    void preorderRejectedByOrderIs400AndBookingCancelled() throws Exception {
        when(orderClient.createPreorder(any()))
                .thenThrow(new kg.foodcity.core.common.error.BadRequestException("Блюдо закончилось"));
        mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(json(table.getId(), null, 2, "+996555000001", """
                                "consent": true,
                                "preorder": {"paymentMethod": "CASH", "items": [{"dishId": 101, "qty": 1}]}""")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Блюдо закончилось"));
        assertThat(reservationRepository.findAll().getFirst().getCancelReason())
                .isEqualTo("Предзаказ не прошёл проверку");
    }

    @org.springframework.beans.factory.annotation.Autowired
    kg.foodcity.core.auth.AppUserRepository userRepository;

    private long saveCustomer(String phone) {
        kg.foodcity.core.auth.AppUser user = new kg.foodcity.core.auth.AppUser();
        user.setPhone(phone);
        user.setName("Клиент");
        user.setPasswordHash("x");
        user.setRole(kg.foodcity.core.auth.Role.CUSTOMER);
        return userRepository.save(user).getId();
    }

    @Test
    void preorderGoesToOrderServiceAndCustomerSeesBooking() throws Exception {
        long me = saveCustomer("+996700111111");
        when(orderClient.createPreorder(any())).thenReturn(new OrderClient.PreorderCreated(5012L, "o".repeat(32), null));
        mvc.perform(post("/api/reservations").with(customer(me)).contentType(MediaType.APPLICATION_JSON)
                        .content(json(table.getId(), null, 2, "+996555000001", """
                                "consent": true, "lang": "kg",
                                "preorder": {"paymentMethod": "CASH", "items": [{"dishId": 101, "qty": 2}]}""")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.preorderOrderId").value(5012))
                .andExpect(jsonPath("$.preorderToken").value("o".repeat(32)));
        reservationRepository.findAll().forEach(r -> assertThat(r.getCustomerId()).isEqualTo(me));
        verify(orderClient).createPreorder(argThat(p -> p.tableNumber().equals("2-01") && p.customerId() == me
                && p.paymentMethod().equals("CASH") && p.lang().equals("kg") && p.items().getFirst().qty() == 2
                && p.scheduledAt().isEqual(tomorrowAt(19))));

        mvc.perform(get("/api/me/reservations").with(customer(me)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].phone").value("+996555000001"));
        mvc.perform(get("/api/me/reservations").with(customer(me + 1))).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void depositPaidMovesToPendingOnceAndChecksPayment() throws Exception {
        create(big.getId(), null, 8, "+996555000001").andExpect(status().isCreated());
        Long id = reservationRepository.findAll().getFirst().getId();
        String url = "/internal/reservations/{id}/deposit-paid";

        mvc.perform(post(url, id).contentType(MediaType.APPLICATION_JSON).content("{\"paymentId\": 9001}"))
                .andExpect(status().isForbidden());
        depositPaid(id, 1L).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/payment-mismatch"));
        depositPaid(id, 9001L).andExpect(status().isNoContent());
        depositPaid(id, 9001L).andExpect(status().isNoContent());
        Reservation r = reservationRepository.findById(id).orElseThrow();
        assertThat(r.getStatus()).isEqualTo(ReservationStatus.PENDING);
        assertThat(r.getDepositPaidAt()).isNotNull();
        depositPaid(999_999L, 9001L).andExpect(status().isNotFound());
    }

    @Test
    void lateDepositForCancelledBookingIsConflict() throws Exception {
        Reservation r = saveReservation(big.getId(), null, tomorrowAt(19), tomorrowAt(21),
                ReservationStatus.CANCELLED, "+996555000001");
        r.setDepositAmount(new BigDecimal("4000.00"));
        r.setDepositPaymentId(77L);
        reservationRepository.save(r);
        depositPaid(r.getId(), 77L).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("/problems/reservation-cancelled"));
    }

    /** Критерий AT-10: возврат депозита по сроку ⚠ — раньше чем за 24 ч возвращается, позже — нет. */
    @Test
    void guestCancelRefundsDepositOnlyBeforeDeadline() throws Exception {
        OffsetDateTime now = OffsetDateTime.now();
        Reservation early = paidDeposit(now.plusHours(48), "+996555000001", 501L);
        Reservation late = paidDeposit(now.plusHours(3), "+996555000002", 502L);

        mvc.perform(post("/api/reservations/{token}/cancel", early.getPublicToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelReason").value("Отменена гостем"))
                .andExpect(jsonPath("$.deposit.status").value("REFUNDED"));
        verify(orderClient).refundDeposit(501L);

        mvc.perform(post("/api/reservations/{token}/cancel", late.getPublicToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deposit.status").value("PAID"));
        verify(orderClient, never()).refundDeposit(502L);

        // повторная отмена — запрещённый переход
        mvc.perform(post("/api/reservations/{token}/cancel", late.getPublicToken())).andExpect(status().isConflict());
    }

    /** H2/M1: возврат после коммита отмены; order недоступен — отмена сохранена, возврат повторит планировщик. */
    @Test
    void refundFailureIsRetriedBySchedulerUntilSuccess() throws Exception {
        Reservation early = paidDeposit(OffsetDateTime.now().plusHours(48), "+996555000001", 501L);
        org.mockito.Mockito.doThrow(new ServiceUnavailableException("нет")).when(orderClient).refundDeposit(501L);
        mvc.perform(post("/api/reservations/{token}/cancel", early.getPublicToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.deposit.status").value("REFUND_PENDING"));
        assertThat(reservationRepository.findById(early.getId()).orElseThrow().getDepositActionAttempts()).isEqualTo(1);

        org.mockito.Mockito.doNothing().when(orderClient).refundDeposit(501L);
        scheduler.run();
        Reservation after = reservationRepository.findById(early.getId()).orElseThrow();
        assertThat(after.getDepositRefundedAt()).isNotNull();
        assertThat(after.getDepositAction()).isNull();
    }

    /** M1: отказ order (404) не повторяется вечно — отметка «нужна ручная проверка». */
    @Test
    void refundRejectedByOrderIsMarkedFailed() throws Exception {
        Reservation early = paidDeposit(OffsetDateTime.now().plusHours(48), "+996555000001", 501L);
        org.mockito.Mockito.doThrow(new kg.foodcity.core.common.error.NotFoundException("нет платежа"))
                .when(orderClient).refundDeposit(501L);
        mvc.perform(post("/api/reservations/{token}/cancel", early.getPublicToken()))
                .andExpect(jsonPath("$.deposit.status").value("REFUND_FAILED"));
        scheduler.run();
        verify(orderClient, org.mockito.Mockito.times(1)).refundDeposit(501L);
    }

    @org.springframework.beans.factory.annotation.Autowired
    BookingScheduler scheduler;

    /** M8: три одновременные заявки с одного телефона на разные столы — проходят ровно две. */
    @Test
    void parallelRequestsFromOnePhoneRespectLimit() throws Exception {
        DiningTable third = saveTable(hallId, "2-03", 4, null);
        List<Integer> statuses = parallel(
                () -> create(table.getId(), null, 2, "+996555999999").andReturn().getResponse().getStatus(),
                () -> create(big.getId(), null, 2, "+996555999999").andReturn().getResponse().getStatus(),
                () -> create(third.getId(), null, 2, "+996555999999").andReturn().getResponse().getStatus());
        assertThat(statuses).containsExactlyInAnyOrder(201, 201, 409);
    }

    /** M8: одновременно бронь зоны и бронь её стола — одна проходит. */
    @Test
    void parallelZoneAndItsTable() throws Exception {
        Zone zone = saveZone(hallId, 20);
        DiningTable inZone = saveTable(hallId, "2-20", 4, zone.getId());
        List<Integer> statuses = parallel(
                () -> create(null, zone.getId(), 10, "+996555000001").andReturn().getResponse().getStatus(),
                () -> create(inZone.getId(), null, 2, "+996555000002").andReturn().getResponse().getStatus());
        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
    }

    /** M8: отмена гостем и сообщение об оплате депозита одновременно — итог согласован в обоих порядках. */
    @Test
    void parallelCancelAndDepositPaid() throws Exception {
        String body = create(big.getId(), null, 8, "+996555000001").andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.publicToken");
        Long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        List<Integer> statuses = parallel(
                () -> mvc.perform(post("/api/reservations/{token}/cancel", token)).andReturn().getResponse().getStatus(),
                () -> depositPaid(id, 9001L).andReturn().getResponse().getStatus());

        Reservation r = reservationRepository.findById(id).orElseThrow();
        assertThat(r.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(statuses.get(0)).isEqualTo(200);
        if (statuses.get(1) == 409) {
            // отмена первой: неоплаченный платёж закрыт, поздние деньги order вернёт по 409
            verify(orderClient).cancelDeposit(9001L);
            assertThat(r.getDepositPaidAt()).isNull();
        } else {
            // оплата первой: депозит оплачен, дальше — обычная отмена с правилом срока
            assertThat(statuses.get(1)).isEqualTo(204);
            assertThat(r.getDepositPaidAt()).isNotNull();
        }
    }

    @Test
    void depositPaidWithAnotherPaymentAfterPaymentIsConflict() throws Exception {
        create(big.getId(), null, 8, "+996555000001").andExpect(status().isCreated());
        Long id = reservationRepository.findAll().getFirst().getId();
        depositPaid(id, 9001L).andExpect(status().isNoContent());
        depositPaid(id, 9002L).andExpect(status().isConflict());
    }

    @SafeVarargs
    private List<Integer> parallel(Callable<Integer>... calls) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(calls.length);
        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> call : calls) {
            futures.add(pool.submit(() -> {
                start.await();
                return call.call();
            }));
        }
        start.countDown();
        List<Integer> result = new ArrayList<>();
        for (Future<Integer> f : futures) {
            result.add(f.get());
        }
        pool.shutdown();
        return result;
    }


    private Reservation paidDeposit(OffsetDateTime start, String phone, Long paymentId) {
        Reservation r = saveReservation(big.getId(), null, start, start.plusHours(2), ReservationStatus.CONFIRMED,
                phone);
        r.setDepositAmount(new BigDecimal("4000.00"));
        r.setDepositPaymentId(paymentId);
        r.setDepositPaidAt(OffsetDateTime.now());
        return reservationRepository.save(r);
    }

    private ResultActions depositPaid(Long id, Long paymentId) throws Exception {
        return mvc.perform(post("/internal/reservations/{id}/deposit-paid", id)
                .header("X-Internal-Key", "test-only-internal-key")
                .contentType(MediaType.APPLICATION_JSON).content("{\"paymentId\": " + paymentId + "}"));
    }

    private ResultActions create(Long tableId, Long zoneId, int guests, String phone) throws Exception {
        return mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON)
                .content(json(tableId, zoneId, guests, phone, "\"consent\": true")));
    }

    static String json(Long tableId, Long zoneId, int guests, String phone, String extra) {
        return """
                {"date": "%s", "time": "19:00", "guests": %d, "name": "Айгерим", "phone": "%s",
                 "tableId": %s, "zoneId": %s, %s}""".formatted(TOMORROW, guests, phone, tableId, zoneId, extra);
    }

    static org.springframework.test.web.servlet.request.RequestPostProcessor customer(long id) {
        return jwt().jwt(j -> j.subject(String.valueOf(id)).claim("role", "CUSTOMER"))
                .authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
    }
}
