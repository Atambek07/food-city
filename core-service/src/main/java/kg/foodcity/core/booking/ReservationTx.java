package kg.foodcity.core.booking;

import static kg.foodcity.core.booking.ReservationStatus.ACTIVE;
import static kg.foodcity.core.booking.ReservationStatus.AWAITING_DEPOSIT;
import static kg.foodcity.core.booking.ReservationStatus.CANCELLED;
import static kg.foodcity.core.booking.ReservationStatus.COMPLETED;
import static kg.foodcity.core.booking.ReservationStatus.CONFIRMED;
import static kg.foodcity.core.booking.ReservationStatus.NO_SHOW;
import static kg.foodcity.core.booking.ReservationStatus.PENDING;
import static kg.foodcity.core.booking.ReservationStatus.SEATED;
import static kg.foodcity.core.setting.SettingKey.BOOKING_DEPOSIT_REFUND_BEFORE;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.core.booking.BookingRules.Period;
import kg.foodcity.core.booking.Reservation.DepositAction;
import kg.foodcity.core.booking.client.OrderClient;
import kg.foodcity.core.booking.dto.ReservationRequest;
import kg.foodcity.core.common.db.DbLock;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.hall.Hall;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.setting.SettingService;
import kg.foodcity.core.table.DiningTable;
import kg.foodcity.core.table.DiningTableRepository;
import kg.foodcity.core.table.QrTokenGenerator;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Короткие транзакции брони — только БД, без HTTP (ревью PR #16, H1/H2): вызовы order делает ReservationService
 * между ними. Каждая транзакция ставит {@code lock_timeout 3s}; переходы берут строку брони {@code FOR UPDATE}.
 */
@Service
public class ReservationTx {

    /** Лимит активных броней на телефон (решение владельца 2026-12-22 «Спам бронями»). */
    static final int MAX_ACTIVE_PER_PHONE = 2;

    /** Как гость отменяет: возврат только раньше срока ⚠; заведение (касса, планировщик) — возврат всегда. */
    enum Refund {
        BY_DEADLINE, ALWAYS
    }

    /** Что нужно ReservationService после вставки для вызовов order. */
    record Created(Long id, BigDecimal deposit, String tableNumber, String publicToken) {
    }

    private final ReservationRepository reservationRepository;
    private final DiningTableRepository tableRepository;
    private final ZoneRepository zoneRepository;
    private final HallRepository hallRepository;
    private final BookingRules rules;
    private final SettingService settings;
    private final QrTokenGenerator tokenGenerator;
    private final DbLock dbLock;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public ReservationTx(ReservationRepository reservationRepository, DiningTableRepository tableRepository,
            ZoneRepository zoneRepository, HallRepository hallRepository, BookingRules rules,
            SettingService settings, QrTokenGenerator tokenGenerator, DbLock dbLock,
            ApplicationEventPublisher events, Clock clock) {
        this.reservationRepository = reservationRepository;
        this.tableRepository = tableRepository;
        this.zoneRepository = zoneRepository;
        this.hallRepository = hallRepository;
        this.rules = rules;
        this.settings = settings;
        this.tokenGenerator = tokenGenerator;
        this.dbLock = dbLock;
        this.events = events;
        this.clock = clock;
    }

    // ───────────── заявка ─────────────

    /**
     * Проверки и вставка брони. Пересечение ловит EXCLUDE (→ 409, гонка двух заявок); лимит телефона — под
     * advisory lock; бронь зоны и её столов — под блокировкой строки зоны.
     */
    @Transactional
    public Created insert(ReservationRequest request, Long customerId) {
        dbLock.lockTimeout();
        if ((request.tableId() == null) == (request.zoneId() == null)) {
            throw new BadRequestException("Выберите стол или зону — что-то одно");
        }
        Period period = rules.period(request.date(), request.time(), request.durationHours());

        dbLock.lock("reservation-phone:" + request.phone());
        if (reservationRepository.countByPhoneAndStatusIn(request.phone(), ACTIVE) >= MAX_ACTIVE_PER_PHONE) {
            throw new ConflictException("На этот номер уже " + MAX_ACTIVE_PER_PHONE
                    + " активные брони. Отмените одну из них или дождитесь визита");
        }

        Reservation r = new Reservation();
        String tableNumber = null;
        if (request.tableId() != null) {
            DiningTable table = bookableTable(request.tableId(), request.guests());
            if (table.getZoneId() != null) {
                lockZone(table.getZoneId());
                if (reservationRepository.busyZoneIds(period.start(), period.busyUntil(), ACTIVE)
                        .contains(table.getZoneId())) {
                    throw new ConflictException("place-taken", "Стол входит в зону, которую уже забронировали на это время");
                }
            }
            r.setHallId(table.getHallId());
            r.setTableId(table.getId());
            tableNumber = table.getNumber();
        } else {
            Zone zone = lockZone(request.zoneId());
            requireBookableHall(zone.getHallId());
            if (zone.getCapacity() < request.guests()) {
                throw new BadRequestException("В зоне до " + zone.getCapacity() + " гостей");
            }
            List<Long> zoneTables = tableRepository.findAllByZoneIdIn(List.of(zone.getId())).stream()
                    .map(DiningTable::getId).toList();
            if (reservationRepository.busyTableIds(period.start(), period.busyUntil(), ACTIVE).stream()
                    .anyMatch(zoneTables::contains)) {
                throw new ConflictException("place-taken", "Часть столов зоны уже забронирована на это время");
            }
            r.setHallId(zone.getHallId());
            r.setZoneId(zone.getId());
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        BigDecimal deposit = rules.deposit(request.zoneId() != null, request.guests());
        r.setPublicToken(tokenGenerator.generate());
        r.setStartsAt(period.start());
        r.setEndsAt(period.end());
        r.setBufferMinutes(period.bufferMinutes());
        r.setGuests(request.guests());
        r.setOccasion(blankToNull(request.occasion()));
        r.setCustomerId(customerId);
        r.setName(request.name().strip());
        r.setPhone(request.phone());
        r.setComment(blankToNull(request.comment()));
        r.setLang(request.lang() == null ? "ru" : request.lang());
        r.setInitialStatus(deposit == null ? PENDING : AWAITING_DEPOSIT);
        r.setPendingSince(deposit == null ? now : null);
        r.setDepositAmount(deposit);
        r.setConsentAt(now);
        r.setCreatedAt(now);
        reservationRepository.saveAndFlush(r);
        return new Created(r.getId(), deposit, tableNumber, r.getPublicToken());
    }

    /** Платёж депозита — сразу после ответа order (L6). Бронь успели отменить — платёж закрываем. */
    @Transactional
    public void attachDepositPayment(Long id, Long paymentId) {
        dbLock.lockTimeout();
        Reservation r = lock(id);
        r.setDepositPaymentId(paymentId);
        if (r.getStatus() == CANCELLED) {
            scheduleDepositAction(r, Refund.ALWAYS);
        }
    }

    /** Ссылки на предзаказ. Бронь успели отменить, пока шёл вызов, — предзаказ отменяем (повторит планировщик). */
    @Transactional
    public Reservation attachPreorder(Long id, OrderClient.PreorderCreated preorder) {
        dbLock.lockTimeout();
        Reservation r = lock(id);
        if (preorder != null) {
            r.setPreorderOrderId(preorder.orderId());
            r.setPreorderOrderToken(preorder.publicToken());
            if (r.getStatus() == CANCELLED) {
                r.setPreorderCancelPending(true);
                events.publishEvent(ReservationChanged.of(r, "STATUS_CHANGED"));
            }
        }
        return r;
    }

    /**
     * Компенсация: order не создал депозит или предзаказ — бронь отменяется, созданный платёж закрывается (H1), а
     * если вызов предзаказа был — предзаказ отменяется по id брони (ответ мог потеряться, M2). Уже отменённой брони
     * действие с депозитом всё равно ставится (M1).
     */
    @Transactional
    public void compensate(Long id, Long paymentId, String reason, boolean preorderAttempted) {
        dbLock.lockTimeout();
        Reservation r = lock(id);
        if (paymentId != null) {
            r.setDepositPaymentId(paymentId);
        }
        if (preorderAttempted) {
            r.setPreorderCancelPending(true);
        }
        if (r.getStatus() != CANCELLED) {
            cancel(r, reason, Refund.ALWAYS);
        } else {
            scheduleDepositAction(r, Refund.ALWAYS);
        }
    }

    // ───────────── отмена и переходы ─────────────

    @Transactional
    public Reservation cancelByToken(String token, String reason) {
        dbLock.lockTimeout();
        Reservation r = reservationRepository.findByPublicTokenForUpdate(token)
                .orElseThrow(ReservationService::notFound);
        cancel(r, reason, Refund.BY_DEADLINE);
        return r;
    }

    @Transactional
    public Reservation cancelById(Long id, String reason, Refund refund) {
        dbLock.lockTimeout();
        Reservation r = lock(id);
        cancel(r, reason, refund);
        return r;
    }

    @Transactional
    public Reservation move(Long id, ReservationStatus next, String event) {
        dbLock.lockTimeout();
        Reservation r = lock(id);
        if (next == NO_SHOW && OffsetDateTime.now(clock).isBefore(r.getStartsAt())) {
            throw new ConflictException("Бронь ещё не началась, отметить неявку нельзя");
        }
        r.moveTo(next, OffsetDateTime.now(clock));
        events.publishEvent(ReservationChanged.of(r, event));
        return r;
    }

    /**
     * Депозит оплачен: {@code AWAITING_DEPOSIT → PENDING}. Повтор с тем же платежом — без изменений. 409 с type
     * {@code payment-mismatch} (другой платёж) или {@code reservation-cancelled} (бронь отменена/истекла) — order
     * возвращает деньги только по этим двум type; прочие 409 ({@code conflict-retry}) он повторяет (AT-10b).
     */
    @Transactional
    public void depositPaid(Long id, Long paymentId) {
        dbLock.lockTimeout();
        Reservation r = lock(id);
        if (!paymentId.equals(r.getDepositPaymentId())) {
            throw new ConflictException("payment-mismatch", "Платёж " + paymentId + " не является депозитом этой брони");
        }
        if (r.getDepositPaidAt() != null) {
            return;
        }
        if (r.getStatus() != AWAITING_DEPOSIT) {
            throw new ConflictException("reservation-cancelled",
                    "Бронь в статусе " + r.getStatus() + ": депозит нужно вернуть гостю");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        r.setDepositPaidAt(now);
        r.moveTo(PENDING, now);
        events.publishEvent(ReservationChanged.of(r, "STATUS_CHANGED"));
    }

    // ───────────── планировщик ─────────────

    @Transactional
    public void expireUnpaidDeposit(Long id) {
        dbLock.lockTimeout();
        Reservation r = lock(id);
        if (r.getStatus() == AWAITING_DEPOSIT) {
            cancel(r, "Депозит не оплачен вовремя", Refund.ALWAYS);
        }
    }

    /**
     * PENDING не подтверждена → CANCELLED с возвратом депозита (decisions №27, «Спам бронями»). Снимаем за
     * {@code before} до начала, только если бронь стала PENDING раньше этого срока — у кассы было время (H3).
     * Ставшую PENDING позже снимаем, когда с начала прошло {@code booking.no_show_after}: стол не держится вечно.
     */
    @Transactional
    public void cancelUnconfirmed(Long id, Duration before, Duration noShowAfter) {
        dbLock.lockTimeout();
        Reservation r = lock(id);
        if (r.getStatus() != PENDING) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime deadline = r.getStartsAt().minus(before);
        OffsetDateTime since = r.getPendingSince() != null ? r.getPendingSince() : r.getCreatedAt();
        boolean hadTime = since.isBefore(deadline) && !now.isBefore(deadline);
        boolean longStarted = !now.isBefore(r.getStartsAt().plus(noShowAfter));
        if (hadTime || longStarted) {
            cancel(r, "Бронь не подтверждена заведением", Refund.ALWAYS);
        }
    }

    @Transactional
    public void markNoShow(Long id) {
        autoMove(id, CONFIRMED, NO_SHOW);
    }

    @Transactional
    public void complete(Long id) {
        autoMove(id, SEATED, COMPLETED);
    }

    /** Напоминание о подтверждённой брони (ТЗ §12) — один раз и только до начала (M6). */
    @Transactional
    public void remind(Long id) {
        dbLock.lockTimeout();
        Reservation r = lock(id);
        OffsetDateTime now = OffsetDateTime.now(clock);
        if (r.getStatus() == CONFIRMED && r.getRemindedAt() == null && r.getStartsAt().isAfter(now)) {
            r.setRemindedAt(now);
            events.publishEvent(ReservationChanged.of(r, "REMINDER"));
        }
    }

    // ───────────── действие с депозитом (учёт попыток) ─────────────

    @Transactional
    public void depositActionDone(Long id, DepositAction action) {
        dbLock.lockTimeout();
        Reservation r = lock(id);
        if (r.getDepositAction() != action) {
            return;
        }
        if (action == DepositAction.REFUND) {
            r.setDepositRefundedAt(OffsetDateTime.now(clock));
        }
        r.setDepositAction(null);
    }

    /** order недоступен: ещё попытка (условный UPDATE, L8); кончились — отметка «нужен человек». */
    @Transactional
    public void depositActionRetry(Long id, int maxAttempts) {
        reservationRepository.countDepositAttempt(id, maxAttempts, false, OffsetDateTime.now(clock));
    }

    /** order отказал (400/404): без повторов, отметка «нужен человек». */
    @Transactional
    public void depositActionFailed(Long id) {
        reservationRepository.countDepositAttempt(id, Integer.MAX_VALUE, true, OffsetDateTime.now(clock));
    }

    @Transactional
    public void preorderCancelDone(Long id) {
        reservationRepository.preorderCancelDone(id);
    }

    @Transactional
    public void preorderCancelRetry(Long id, int maxAttempts, boolean giveUp) {
        reservationRepository.countPreorderCancelAttempt(id, maxAttempts, giveUp, OffsetDateTime.now(clock));
    }

    // ───────────── общее ─────────────

    /**
     * Отмена: статус, причина, действие с депозитом и флаг отмены предзаказа (выполняет ReservationService после
     * коммита, повторяет планировщик) и событие для уведомления.
     */
    private void cancel(Reservation r, String reason, Refund refund) {
        r.moveTo(CANCELLED, OffsetDateTime.now(clock));
        r.setCancelReason(reason);
        scheduleDepositAction(r, refund);
        if (r.getPreorderOrderId() != null) {
            r.setPreorderCancelPending(true);
        }
        events.publishEvent(ReservationChanged.of(r, "STATUS_CHANGED"));
    }

    /**
     * Оплаченный депозит — вернуть, если заведение отменяет или гость раньше {@code booking.deposit.refund_before} ⚠
     * (ТЗ §6.6); неоплаченный платёж — закрыть (H4).
     */
    private void scheduleDepositAction(Reservation r, Refund refund) {
        if (r.getDepositPaymentId() == null || r.getDepositRefundedAt() != null) {
            return;
        }
        if (r.getDepositPaidAt() == null) {
            r.setDepositAction(DepositAction.VOID);
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        boolean early = now.isBefore(r.getStartsAt().minus(settings.getDuration(BOOKING_DEPOSIT_REFUND_BEFORE)));
        if (refund == Refund.ALWAYS || early) {
            r.setDepositAction(DepositAction.REFUND);
        }
    }

    private void autoMove(Long id, ReservationStatus from, ReservationStatus to) {
        dbLock.lockTimeout();
        Reservation r = lock(id);
        if (r.getStatus() == from) {
            r.moveTo(to, OffsetDateTime.now(clock));
            events.publishEvent(ReservationChanged.of(r, "STATUS_CHANGED"));
        }
    }

    private Reservation lock(Long id) {
        return reservationRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Бронь с id " + id + " не найдена"));
    }

    private DiningTable bookableTable(Long tableId, int guests) {
        DiningTable table = tableRepository.findLockedById(tableId)
                .orElseThrow(() -> new BadRequestException("Стол с id " + tableId + " не найден"));
        if (!table.isActive() || !table.isBookable()) {
            throw new BadRequestException("Стол " + table.getNumber() + " не бронируется");
        }
        requireBookableHall(table.getHallId());
        if (table.getCapacity() < guests) {
            throw new BadRequestException("За столом " + table.getNumber() + " до " + table.getCapacity() + " гостей");
        }
        return table;
    }

    private void requireBookableHall(Long hallId) {
        if (!hallRepository.findById(hallId).map(Hall::isBookable).orElse(false)) {
            throw new BadRequestException("Этот зал не бронируется");
        }
    }

    private Zone lockZone(Long zoneId) {
        return zoneRepository.findByIdForUpdate(zoneId)
                .orElseThrow(() -> new BadRequestException("Зона с id " + zoneId + " не найдена"));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
