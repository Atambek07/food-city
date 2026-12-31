package kg.foodcity.core.booking;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import kg.foodcity.core.booking.Reservation.DepositAction;
import kg.foodcity.core.booking.client.OrderClient;
import kg.foodcity.core.booking.dto.ReservationRequest;
import kg.foodcity.core.booking.dto.ReservationResponse.Place;
import kg.foodcity.core.booking.dto.ReservationResponse;
import kg.foodcity.core.common.config.AppProperties;
import kg.foodcity.core.common.error.ApiException;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.error.ServiceUnavailableException;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.table.DiningTable;
import kg.foodcity.core.table.DiningTableRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Жизнь брони (ТЗ §6.6, §10) для контроллеров и планировщика. Сам транзакций не открывает: БД — короткие
 * транзакции {@link ReservationTx}, а HTTP к order — между ними, без блокировок (ревью PR #16, H1/H2).
 * <p>
 * Заявка: (1) вставка и коммит, (2) депозит и предзаказ в order, (3) запись их id. Сбой (2) — компенсация:
 * бронь отменяется, созданный платёж депозита закрывается, гостю ошибка order (503, или 400/404/409 с его текстом).
 * Отмена: коммит статуса, потом возврат/закрытие депозита; не вышло — повторит планировщик.
 */
@Service
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);

    /** Попыток вернуть/закрыть депозит при недоступном order: планировщик раз в минуту → около часа. */
    static final int MAX_DEPOSIT_ATTEMPTS = 60;

    private final ReservationTx tx;
    private final ReservationRepository reservationRepository;
    private final OrderClient orderClient;
    private final DiningTableRepository tableRepository;
    private final ZoneRepository zoneRepository;
    private final Clock clock;
    private final String telegramBot;

    public ReservationService(ReservationTx tx, ReservationRepository reservationRepository,
            DiningTableRepository tableRepository, ZoneRepository zoneRepository, OrderClient orderClient,
            Clock clock, AppProperties app) {
        String telegramBot = app.telegramBotUsername() != null ? app.telegramBotUsername() : "";
        this.tx = tx;
        this.reservationRepository = reservationRepository;
        this.tableRepository = tableRepository;
        this.zoneRepository = zoneRepository;
        this.orderClient = orderClient;
        this.clock = clock;
        this.telegramBot = telegramBot;
    }

    // ───────────── гость и клиент ─────────────

    public ReservationResponse create(ReservationRequest request, Long customerId) {
        ReservationTx.Created created = tx.insert(request, customerId);
        Long paymentId = null;
        OrderClient.PreorderCreated preorder = null;
        boolean preorderAttempted = false;
        try {
            if (created.deposit() != null) {
                paymentId = orderClient.createDeposit(created.id(), created.deposit(), created.publicToken());
                // id платежа — сразу в БД (L6): упадёт дальше — компенсация уже знает, что закрывать
                tx.attachDepositPayment(created.id(), paymentId);
            }
            if (request.preorder() != null) {
                preorderAttempted = true;
                Reservation r = reservationRepository.findById(created.id()).orElseThrow();
                preorder = orderClient.createPreorder(new OrderClient.PreorderRequest(r.getId(), r.getStartsAt(),
                        customerId, r.getName(), r.getPhone(), r.getLang(), request.preorder().paymentMethod().name(),
                        created.tableNumber(), request.preorder().items()));
            }
        } catch (RuntimeException e) {
            tx.compensate(created.id(), paymentId, e instanceof BadRequestException
                    ? "Предзаказ не прошёл проверку" : "Сервис заказов недоступен", preorderAttempted);
            runDepositAction(created.id());
            throw e;
        }
        Reservation r = tx.attachPreorder(created.id(), preorder);
        runDepositAction(r.getId());
        return guest(reload(r.getId()));
    }

    /** Страница брони по секретной ссылке {@code /b/{token}}: телефон маскируется. */
    public ReservationResponse getByToken(String token) {
        return guest(byToken(token));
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
        return staffList(reservationRepository.findAllByCustomerIdOrderByStartsAtDesc(customerId));
    }

    /** Гость отменяет сам: депозит вернётся, если до начала больше срока возврата ⚠. */
    public ReservationResponse cancelByGuest(String token) {
        Long id = tx.cancelByToken(token, "Отменена гостем").getId();
        runDepositAction(id);
        return guest(reload(id));
    }

    // ───────────── касса ─────────────

    public List<ReservationResponse> findForDay(LocalDate date) {
        OffsetDateTime from = date.atStartOfDay(clock.getZone()).toOffsetDateTime();
        return staffList(reservationRepository
                .findAllByStartsAtGreaterThanEqualAndStartsAtLessThanOrderByStartsAtAsc(from, from.plusDays(1)));
    }

    public ReservationResponse confirm(Long id) {
        return staff(tx.move(id, ReservationStatus.CONFIRMED, "CONFIRMED"));
    }

    /** «Гости пришли». */
    public ReservationResponse seat(Long id) {
        return staff(tx.move(id, ReservationStatus.SEATED, "STATUS_CHANGED"));
    }

    /** Неявка вручную — только после начала брони. */
    public ReservationResponse noShow(Long id) {
        return staff(tx.move(id, ReservationStatus.NO_SHOW, "STATUS_CHANGED"));
    }

    /** Касса отменяет или отклоняет с причиной: решение заведения — депозит возвращается всегда (M4). */
    public ReservationResponse cancelByStaff(Long id, String reason) {
        tx.cancelById(id, reason.strip(), ReservationTx.Refund.ALWAYS);
        runDepositAction(id);
        return staff(reload(id));
    }

    // ───────────── order → core ─────────────

    public void depositPaid(Long id, Long paymentId) {
        tx.depositPaid(id, paymentId);
    }

    // ───────────── депозит в order (после коммита, повторяет планировщик) ─────────────

    /**
     * Выполнить отложенное действие с депозитом: вернуть (REFUND) или закрыть неоплаченный (VOID). order
     * недоступен — попытка засчитана, повторит планировщик; order отказал (400/404) — отметка «нужен человек».
     * 409 «уже возвращён / уже оплачен» OrderClient считает выполненным. Ошибки наружу не бросает.
     */
    public void runDepositAction(Long id) {
        Reservation r = reservationRepository.findById(id).orElse(null);
        if (r == null || r.getDepositAction() == null || r.getDepositActionFailedAt() != null) {
            return;
        }
        DepositAction action = r.getDepositAction();
        try {
            if (action == DepositAction.REFUND) {
                orderClient.refundDeposit(r.getDepositPaymentId());
            } else {
                orderClient.cancelDeposit(r.getDepositPaymentId());
            }
            tx.depositActionDone(id, action);
        } catch (ServiceUnavailableException e) {
            log.warn("Депозит брони {} ({}): order недоступен, повторим", id, action);
            tx.depositActionRetry(id, MAX_DEPOSIT_ATTEMPTS);
        } catch (ApiException e) {
            log.error("Депозит брони {} ({}): order отказал — {}. Нужна ручная проверка", id, action, e.getMessage());
            tx.depositActionFailed(id);
        }
    }

    /**
     * Отменить предзаказ отменённой брони в order (M3): по id заказа, а если он неизвестен (ответ preorder
     * потерялся) — по id брони (M2). Недоступность — попытка засчитана, повторит планировщик; отказ 400/409 —
     * отметка «нужен человек». Ошибки наружу не бросает.
     */
    public void runPreorderCancel(Long id) {
        Reservation r = reservationRepository.findById(id).orElse(null);
        if (r == null || !r.isPreorderCancelPending() || r.getPreorderCancelFailedAt() != null) {
            return;
        }
        String reason = r.getCancelReason() != null ? r.getCancelReason() : "Бронь отменена";
        try {
            if (r.getPreorderOrderId() != null) {
                orderClient.cancelPreorder(r.getPreorderOrderId(), id, reason);
            } else {
                orderClient.cancelPreorderByReservation(id, reason);
            }
            tx.preorderCancelDone(id);
        } catch (ServiceUnavailableException e) {
            log.warn("Предзаказ брони {}: order недоступен, повторим", id);
            tx.preorderCancelRetry(id, MAX_DEPOSIT_ATTEMPTS, false);
        } catch (ApiException e) {
            log.error("Предзаказ брони {}: order отказал — {}. Нужна ручная проверка", id, e.getMessage());
            tx.preorderCancelRetry(id, MAX_DEPOSIT_ATTEMPTS, true);
        }
    }

    // ───────────── общее ─────────────

    private ReservationResponse staff(Reservation r) {
        return ReservationResponse.forStaff(r, place(r), clock.getZone());
    }

    private ReservationResponse guest(Reservation r) {
        return ReservationResponse.forGuest(r, place(r), clock.getZone());
    }

    private Place place(Reservation r) {
        String number = r.getTableId() == null ? null
                : tableRepository.findById(r.getTableId()).map(DiningTable::getNumber).orElse(null);
        LocalizedText zoneName = r.getZoneId() == null ? null
                : zoneRepository.findById(r.getZoneId()).map(ReservationService::zoneName).orElse(null);
        return new Place(number, zoneName);
    }

    /** Список дня — столы и зоны двумя запросами, а не по запросу на бронь. */
    private List<ReservationResponse> staffList(List<Reservation> list) {
        Map<Long, String> numbers = tableRepository
                .findAllById(list.stream().map(Reservation::getTableId).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(DiningTable::getId, DiningTable::getNumber));
        Map<Long, LocalizedText> zones = zoneRepository
                .findAllById(list.stream().map(Reservation::getZoneId).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(Zone::getId, ReservationService::zoneName));
        return list.stream()
                .map(r -> ReservationResponse.forStaff(r, new Place(numbers.get(r.getTableId()), zones.get(r.getZoneId())),
                        clock.getZone()))
                .toList();
    }

    private static LocalizedText zoneName(Zone z) {
        return new LocalizedText(z.getNameKg(), z.getNameRu());
    }

    private Reservation reload(Long id) {
        return reservationRepository.findById(id).orElseThrow();
    }

    private Reservation byToken(String token) {
        return reservationRepository.findByPublicToken(token).orElseThrow(ReservationService::notFound);
    }

    /** Токен в текст ошибки не пишем — это секрет ссылки. */
    static NotFoundException notFound() {
        return new NotFoundException("Бронь не найдена: проверьте ссылку");
    }
}
