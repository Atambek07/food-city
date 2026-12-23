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
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.core.booking.BookingRules.Period;
import kg.foodcity.core.booking.client.OrderClient;
import kg.foodcity.core.booking.dto.ReservationRequest;
import kg.foodcity.core.booking.dto.ReservationResponse;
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
import kg.foodcity.core.common.error.ServiceUnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Жизнь брони (ТЗ §6.6, §10): заявка, депозит, предзаказ, переходы кассира, отмена с возвратом депозита и
 * автоматические переходы планировщика. Каждый переход берёт строку брони под блокировку ({@code FOR UPDATE}):
 * кассир, планировщик и сообщение об оплате депозита не перетирают друг друга.
 */
@Service
@Transactional(readOnly = true)
public class ReservationService {

    /** Лимит активных броней на телефон (решение владельца 2026-12-22 «Спам бронями»). */
    static final int MAX_ACTIVE_PER_PHONE = 2;

    private final ReservationRepository reservationRepository;
    private final DiningTableRepository tableRepository;
    private final ZoneRepository zoneRepository;
    private final HallRepository hallRepository;
    private final BookingRules rules;
    private final SettingService settings;
    private final OrderClient orderClient;
    private final QrTokenGenerator tokenGenerator;
    private final DbLock dbLock;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final String telegramBot;

    public ReservationService(ReservationRepository reservationRepository, DiningTableRepository tableRepository,
            ZoneRepository zoneRepository, HallRepository hallRepository, BookingRules rules,
            SettingService settings, OrderClient orderClient, QrTokenGenerator tokenGenerator, DbLock dbLock,
            ApplicationEventPublisher events, Clock clock,
            @Value("${app.telegram-bot-username:}") String telegramBot) {
        this.reservationRepository = reservationRepository;
        this.tableRepository = tableRepository;
        this.zoneRepository = zoneRepository;
        this.hallRepository = hallRepository;
        this.rules = rules;
        this.settings = settings;
        this.orderClient = orderClient;
        this.tokenGenerator = tokenGenerator;
        this.dbLock = dbLock;
        this.events = events;
        this.clock = clock;
        this.telegramBot = telegramBot;
    }

    // ───────────── гость и клиент ─────────────

    /**
     * Заявка на бронь. Пересечение с другой бронью стола/зоны ловит EXCLUDE при вставке (→ 409, гонка двух заявок).
     * Депозит и предзаказ создаются в order внутри той же транзакции: не ответил order — бронь не сохраняется (503).
     */
    @Transactional
    public ReservationResponse create(ReservationRequest request, Long customerId) {
        if ((request.tableId() == null) == (request.zoneId() == null)) {
            throw new BadRequestException("Выберите стол или зону — что-то одно");
        }
        Period period = rules.period(request.date(), request.time(), request.durationHours());

        // замок на телефон: две одновременные заявки с одного номера не проскочат лимит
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
                if (reservationRepository.busyZoneIds(period.start(), period.end(), ACTIVE)
                        .contains(table.getZoneId())) {
                    throw new ConflictException("Стол входит в зону, которую уже забронировали на это время");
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
            if (reservationRepository.busyTableIds(period.start(), period.end(), ACTIVE).stream()
                    .anyMatch(zoneTables::contains)) {
                throw new ConflictException("Часть столов зоны уже забронирована на это время");
            }
            r.setHallId(zone.getHallId());
            r.setZoneId(zone.getId());
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        BigDecimal deposit = rules.deposit(request.zoneId() != null, request.guests());
        r.setPublicToken(tokenGenerator.generate());
        r.setStartsAt(period.start());
        r.setEndsAt(period.end());
        r.setGuests(request.guests());
        r.setOccasion(blankToNull(request.occasion()));
        r.setCustomerId(customerId);
        r.setName(request.name().strip());
        r.setPhone(request.phone());
        r.setComment(blankToNull(request.comment()));
        r.setLang(request.lang() == null ? "ru" : request.lang());
        r.setInitialStatus(deposit == null ? PENDING : AWAITING_DEPOSIT);
        r.setDepositAmount(deposit);
        r.setConsentAt(now);
        r.setCreatedAt(now);
        // flush сразу: нарушение EXCLUDE должно случиться до вызовов order, а id нужен для депозита и предзаказа
        reservationRepository.saveAndFlush(r);

        if (deposit != null) {
            r.setDepositPaymentId(orderClient.createDeposit(r.getId(), deposit));
        }
        if (request.preorder() != null) {
            OrderClient.PreorderCreated preorder = orderClient.createPreorder(new OrderClient.PreorderRequest(
                    r.getId(), r.getStartsAt(), customerId, r.getName(), r.getPhone(), r.getLang(),
                    request.preorder().paymentMethod().name(), tableNumber, request.preorder().items()));
            r.setPreorderOrderId(preorder.orderId());
            r.setPreorderOrderToken(preorder.publicToken());
        }
        return ReservationResponse.forGuest(r, clock.getZone());
    }

    /** Страница брони по секретной ссылке {@code /b/{token}}: телефон маскируется. */
    public ReservationResponse getByToken(String token) {
        return ReservationResponse.forGuest(byToken(token), clock.getZone());
    }

    /** {@code https://t.me/<бот>?start=r_<токен>} — формат бота order-service (AT-11). */
    public String telegramLink(String token) {
        Reservation r = byToken(token);
        if (telegramBot == null || telegramBot.isBlank()) {
            throw new ServiceUnavailableException("Уведомления в Telegram сейчас недоступны");
        }
        return "https://t.me/" + telegramBot + "?start=r_" + r.getPublicToken();
    }

    public List<ReservationResponse> findMine(Long customerId) {
        return reservationRepository.findAllByCustomerIdOrderByStartsAtDesc(customerId).stream()
                .map(r -> ReservationResponse.forStaff(r, clock.getZone()))
                .toList();
    }

    /** Гость отменяет сам: депозит вернётся, если до начала больше срока возврата ⚠. */
    @Transactional
    public ReservationResponse cancelByGuest(String token) {
        Reservation r = reservationRepository.findByPublicTokenForUpdate(token)
                .orElseThrow(ReservationService::notFound);
        cancel(r, "Отменена гостем", false);
        return ReservationResponse.forGuest(r, clock.getZone());
    }

    // ───────────── касса ─────────────

    public List<ReservationResponse> findForDay(LocalDate date) {
        OffsetDateTime from = date.atStartOfDay(clock.getZone()).toOffsetDateTime();
        return reservationRepository
                .findAllByStartsAtGreaterThanEqualAndStartsAtLessThanOrderByStartsAtAsc(from, from.plusDays(1))
                .stream()
                .map(r -> ReservationResponse.forStaff(r, clock.getZone()))
                .toList();
    }

    @Transactional
    public ReservationResponse confirm(Long id) {
        Reservation r = lock(id);
        r.moveTo(CONFIRMED);
        events.publishEvent(ReservationChanged.of(r, "CONFIRMED"));
        return ReservationResponse.forStaff(r, clock.getZone());
    }

    /** «Гости пришли». */
    @Transactional
    public ReservationResponse seat(Long id) {
        return staffMove(id, SEATED);
    }

    /** Неявка вручную — только после начала брони (до начала гости ещё могут прийти). */
    @Transactional
    public ReservationResponse noShow(Long id) {
        Reservation r = lock(id);
        if (OffsetDateTime.now(clock).isBefore(r.getStartsAt())) {
            throw new ConflictException("Бронь ещё не началась, отметить неявку нельзя");
        }
        r.moveTo(NO_SHOW);
        events.publishEvent(ReservationChanged.of(r, "STATUS_CHANGED"));
        return ReservationResponse.forStaff(r, clock.getZone());
    }

    /** Кассир отклоняет или отменяет с причиной; возврат депозита — по тому же сроку, что у гостя (core.yaml). */
    @Transactional
    public ReservationResponse cancelByStaff(Long id, String reason) {
        Reservation r = lock(id);
        cancel(r, reason.strip(), false);
        return ReservationResponse.forStaff(r, clock.getZone());
    }

    // ───────────── order → core ─────────────

    /**
     * Депозит оплачен: {@code AWAITING_DEPOSIT → PENDING}. Повтор с тем же платежом — без изменений. Бронь уже
     * отменена (не дождалась оплаты) → 409: деньги пришли поздно, order должен вернуть их сам.
     */
    @Transactional
    public void depositPaid(Long id, Long paymentId) {
        Reservation r = lock(id);
        if (!paymentId.equals(r.getDepositPaymentId())) {
            throw new ConflictException("Платёж " + paymentId + " не является депозитом этой брони");
        }
        if (r.getDepositPaidAt() != null) {
            return;
        }
        if (r.getStatus() != AWAITING_DEPOSIT) {
            throw new ConflictException("Бронь в статусе " + r.getStatus() + ": депозит нужно вернуть гостю");
        }
        r.setDepositPaidAt(OffsetDateTime.now(clock));
        r.moveTo(PENDING);
        events.publishEvent(ReservationChanged.of(r, "STATUS_CHANGED"));
    }

    // ───────────── планировщик (каждый вызов — своя транзакция) ─────────────

    /** Депозит не оплачен за {@code booking.deposit.pay_timeout} → CANCELLED. */
    @Transactional
    public void expireUnpaidDeposit(Long id) {
        Reservation r = lock(id);
        if (r.getStatus() == AWAITING_DEPOSIT) {
            cancel(r, "Депозит не оплачен вовремя", false);
        }
    }

    /** PENDING не подтверждена кассиром к сроку → CANCELLED, депозит возвращается всегда (decisions №27). */
    @Transactional
    public void cancelUnconfirmed(Long id) {
        Reservation r = lock(id);
        if (r.getStatus() == PENDING) {
            cancel(r, "Бронь не подтверждена заведением", true);
        }
    }

    /** Гости не отмечены через {@code booking.no_show_after} после начала → NO_SHOW, депозит не возвращается. */
    @Transactional
    public void markNoShow(Long id) {
        Reservation r = lock(id);
        if (r.getStatus() == CONFIRMED) {
            r.moveTo(NO_SHOW);
            events.publishEvent(ReservationChanged.of(r, "STATUS_CHANGED"));
        }
    }

    /** Время брони вышло, гости сидели → COMPLETED. */
    @Transactional
    public void complete(Long id) {
        Reservation r = lock(id);
        if (r.getStatus() == SEATED) {
            r.moveTo(COMPLETED);
            events.publishEvent(ReservationChanged.of(r, "STATUS_CHANGED"));
        }
    }

    /** Напоминание о подтверждённой брони (ТЗ §12) — один раз. */
    @Transactional
    public void remind(Long id) {
        Reservation r = lock(id);
        if (r.getStatus() == CONFIRMED && r.getRemindedAt() == null) {
            r.setRemindedAt(OffsetDateTime.now(clock));
            events.publishEvent(ReservationChanged.of(r, "REMINDER"));
        }
    }

    // ───────────── общее ─────────────

    /**
     * Отмена: статус, причина, возврат депозита и (после коммита) отмена предзаказа и уведомление. Возврат — если
     * депозит оплачен и {@code alwaysRefund} или до начала больше {@code booking.deposit.refund_before} ⚠ (ТЗ §6.6).
     * order не вернул деньги → 503, отмена не сохраняется: гость или планировщик повторят.
     */
    private void cancel(Reservation r, String reason, boolean alwaysRefund) {
        r.moveTo(CANCELLED);
        r.setCancelReason(reason);
        OffsetDateTime now = OffsetDateTime.now(clock);
        boolean early = now.isBefore(r.getStartsAt().minus(settings.getDuration(BOOKING_DEPOSIT_REFUND_BEFORE)));
        if (r.isDepositHeld() && (alwaysRefund || early)) {
            orderClient.refundDeposit(r.getDepositPaymentId());
            r.setDepositRefundedAt(now);
        }
        events.publishEvent(ReservationChanged.of(r, "STATUS_CHANGED"));
    }

    private ReservationResponse staffMove(Long id, ReservationStatus next) {
        Reservation r = lock(id);
        r.moveTo(next);
        events.publishEvent(ReservationChanged.of(r, "STATUS_CHANGED"));
        return ReservationResponse.forStaff(r, clock.getZone());
    }

    private Reservation lock(Long id) {
        return reservationRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Бронь с id " + id + " не найдена"));
    }

    private Reservation byToken(String token) {
        return reservationRepository.findByPublicToken(token).orElseThrow(ReservationService::notFound);
    }

    /** Токен в текст ошибки не пишем — это секрет ссылки. */
    private static NotFoundException notFound() {
        return new NotFoundException("Бронь не найдена: проверьте ссылку");
    }

    private DiningTable bookableTable(Long tableId, int guests) {
        DiningTable table = tableRepository.findById(tableId)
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
