package kg.foodcity.order.visit;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import kg.foodcity.order.audit.AuditService;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.common.security.OwnershipGuard;
import kg.foodcity.order.order.DbLock;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderChangedEvent;
import kg.foodcity.order.order.OrderNumberService;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.OrderService;
import kg.foodcity.order.order.OrderStatusService;
import kg.foodcity.order.order.OrderStatus;
import kg.foodcity.order.order.PaymentStatus;
import kg.foodcity.order.order.VenueOrder;
import kg.foodcity.order.order.VenueOrderStatus;
import kg.foodcity.order.order.client.CoreClient;
import kg.foodcity.order.order.dto.StaffOrderResponse;
import kg.foodcity.order.payment.Payment;
import kg.foodcity.order.payment.PaymentRepository;
import kg.foodcity.order.payment.PaymentService;
import kg.foodcity.order.shift.ShiftService;
import kg.foodcity.order.waiter.dto.Bill.VenueAmount;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Обслуживание стола (ТЗ v1.0 §6.3, §9.6). Официант своего зала открывает стол (только на смене), все заказы зала по
 * этому столу собираются в визит, счёт и оплата — по визиту. Стол освобождается после оплаты и уборки.
 * Параллельные действия: advisory-блокировка «стол» при открытии/привязке заказа, строка визита — при переходах.
 */
@Service
public class VisitService {

    private final TableVisitRepository visits;
    private final OrderRepository orders;
    private final PaymentRepository payments;
    private final PaymentService paymentService;
    private final OrderNumberService numbers;
    private final CoreClient core;
    private final ShiftService shifts;
    private final OwnershipGuard guard;
    private final DbLock dbLock;
    private final AuditService audit;
    private final Clock clock;

    private final OrderStatusService statusService;
    private final kg.foodcity.order.cashier.CashShiftService cashShifts;

    public VisitService(TableVisitRepository visits, OrderRepository orders, PaymentRepository payments,
            PaymentService paymentService, OrderNumberService numbers, CoreClient core, ShiftService shifts,
            OwnershipGuard guard, DbLock dbLock, AuditService audit, Clock clock, OrderStatusService statusService,
            kg.foodcity.order.cashier.CashShiftService cashShifts) {
        this.cashShifts = cashShifts;
        this.statusService = statusService;
        this.visits = visits;
        this.orders = orders;
        this.payments = payments;
        this.paymentService = paymentService;
        this.numbers = numbers;
        this.core = core;
        this.shifts = shifts;
        this.guard = guard;
        this.dbLock = dbLock;
        this.audit = audit;
        this.clock = clock;
    }

    public record OpenRequest(@NotBlank(message = "Укажите стол") String tableQrToken,
            @Min(value = 1, message = "Гостей — от 1 до 100") @Max(value = 100, message = "Гостей — от 1 до 100")
            Integer guests) {
    }

    public record PayRequest(Payment.Method method, Long cashShiftId) {
    }

    /** Стол в списке: сумма заказов, остаток к оплате, «мой» — я ответственный. */
    public record VisitSummary(Long id, String tableNumber, Long hallId, Integer guests, Long waiterId, boolean mine,
            String coverFor, VisitStatus status, OffsetDateTime openedAt, OffsetDateTime billRequestedAt, OffsetDateTime paidAt,
            int ordersCount, BigDecimal total, BigDecimal amountDue) {
    }

    public record VisitDetail(VisitSummary visit, List<StaffOrderResponse> orders, List<VenueAmount> byVenue) {
    }

    @Transactional(readOnly = true)
    public List<VisitSummary> listMyHall(Jwt user) {
        List<TableVisit> active = visits.findActiveInHall(guard.currentHallId());
        Map<Long, List<Order>> byVisit = ordersOf(active.stream().map(TableVisit::getId).toList());
        Long me = ShiftService.userId(user);
        Map<Long, String> covers = shifts.coveredWaiters(me);
        return active.stream().map(v -> summary(v, byVisit.getOrDefault(v.getId(), List.of()), me,
                covers.get(v.getWaiterId()))).toList();
    }

    @Transactional
    public VisitDetail open(OpenRequest request, Jwt user) {
        Long me = ShiftService.userId(user);
        shifts.requireOnShift(me);
        CoreClient.TablePublic table = core.table(request.tableQrToken().strip());
        guard.checkHall(table.hall().id());
        dbLock.lock(tableKey(table.hall().id(), table.number()));
        if (visits.findActive(table.hall().id(), table.number()).isPresent()) {
            throw new ConflictException("Стол " + table.number() + " уже обслуживается");
        }
        TableVisit visit = new TableVisit(OrderService.newPublicToken(), table.hall().id(), table.number(),
                request.guests(), me, now());
        try {
            visits.saveAndFlush(visit);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("Стол " + table.number() + " уже обслуживается");
        }
        audit.record("VISIT_OPEN", "visit", visit.getId(), Map.of("table", table.number()));
        return detail(visit, me);
    }

    @Transactional(readOnly = true)
    public VisitDetail get(Long id, Jwt user) {
        TableVisit visit = visits.findById(id).orElseThrow(VisitService::notFound);
        guard.checkHall(visit.getHallId());
        return detail(visit, ShiftService.userId(user));
    }

    @Transactional
    public VisitDetail requestBill(Long id, Jwt user) {
        TableVisit visit = lockOwnHall(id);
        if (liveOrders(visit).isEmpty()) {
            throw new ConflictException("На столе нет заказов");
        }
        visit.moveTo(VisitStatus.BILL_REQUESTED, now());
        audit.record("VISIT_BILL_REQUESTED", "visit", id, Map.of("table", visit.getTableNumber()));
        return detail(visit, ShiftService.userId(user));
    }

    /** Платёж стола: способ, сумма (null — весь остаток), сколько дал гость наличными (для сдачи). */
    /** {@code cashShiftId} — касса, куда официант отнёс наличные (нужна, если открыто несколько касс). */
    public record PaymentRequest(Payment.Method method, BigDecimal amount, BigDecimal received, Long cashShiftId) {
    }

    /** Стол после платежа и сдача гостю (только наличные с указанным «получено»). */
    public record PaymentResult(VisitDetail detail, BigDecimal accepted, BigDecimal change) {
    }

    /**
     * Частичная и комбинированная оплата стола (R4a, ТЗ v1.0 §6.7): сумма раскладывается по неоплаченным заказам
     * стола по возрастанию id (тот же порядок блокировок, что в оплате стола). Больше остатка — 400; «получено»
     * меньше суммы — 400. Повтор того же {@code Idempotency-Key} ничего не списывает второй раз.
     */
    @Transactional
    public PaymentResult addPayment(Long id, PaymentRequest request, String idempotencyKey, Jwt user) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 64) {
            throw new BadRequestException("Нужен заголовок Idempotency-Key (до 64 символов)");
        }
        if (request.method() == null || request.method() == Payment.Method.ONLINE) {
            throw new BadRequestException("Способ оплаты на месте: CASH, CARD или QR");
        }
        TableVisit visit = lockOwnHall(id);
        BigDecimal zero = BigDecimal.ZERO.setScale(2);
        if (payments.existsByIdempotencyKey(idempotencyKey)) {
            return new PaymentResult(detail(visit, ShiftService.userId(user)), zero, zero);
        }
        BigDecimal due = summary(visit, liveOrders(visit), null, null).amountDue();
        if (due.signum() == 0) {
            throw new ConflictException("Нечего оплачивать: стол уже оплачен");
        }
        BigDecimal amount = request.amount() == null ? due : request.amount().setScale(2, java.math.RoundingMode.UNNECESSARY);
        if (amount.signum() <= 0 || amount.compareTo(due) > 0) {
            throw new BadRequestException("Сумма — больше 0 и не больше остатка " + due.toPlainString());
        }
        BigDecimal change = zero;
        if (request.received() != null) {
            if (request.method() != Payment.Method.CASH || request.received().compareTo(amount) < 0) {
                throw new BadRequestException("«Получено» — только для наличных и не меньше суммы");
            }
            change = request.received().subtract(amount).setScale(2, java.math.RoundingMode.HALF_UP);
        }
        Long cashShiftId = request.method() == Payment.Method.CASH ? cashShifts.forStaff(request.cashShiftId()) : null;
        BigDecimal left = amount;
        for (Order order : liveOrders(visit).stream().filter(o -> o.getPaymentStatus() != PaymentStatus.PAID)
                .sorted(Comparator.comparing(Order::getId)).toList()) {
            if (left.signum() <= 0) {
                break;
            }
            left = left.subtract(paymentService.payOnSitePart(order.getId(), request.method(), left, user.getSubject(),
                    cashShiftId, idempotencyKey));
        }
        recalc(visit);
        audit.record("VISIT_PAYMENT", "visit", id, Map.of("method", request.method().name(),
                "amount", amount.subtract(left).toPlainString(), "change", change.toPlainString()));
        return new PaymentResult(detail(visit, ShiftService.userId(user)), amount.subtract(left), change);
    }

    private Map<Long, BigDecimal> paidNet(List<Long> orderIds) {
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        return payments.paidNetByOrderIds(orderIds).stream()
                .collect(Collectors.toMap(r -> (Long) r[0], r -> ((BigDecimal) r[1]).setScale(2)));
    }

    /** «Оплачено: весь стол» одним способом (остаток с учётом частичных оплат). */
    @Transactional
    public VisitDetail pay(Long id, Payment.Method method, Long requestedShift, Jwt user) {
        TableVisit visit = lockOwnHall(id);
        List<Order> unpaid = liveOrders(visit).stream().filter(o -> o.getPaymentStatus() != PaymentStatus.PAID).toList();
        if (unpaid.isEmpty()) {
            throw new ConflictException("Нечего оплачивать: стол уже оплачен");
        }
        String staffId = user.getSubject();
        Long cashShiftId = method == Payment.Method.CASH ? cashShifts.forStaff(requestedShift) : null;
        // заказы по id по порядку: блокировки строк заказов всегда в одном порядке
        unpaid.stream().map(Order::getId).sorted().forEach(orderId -> paymentService.markPaidOnSite(orderId, method, staffId, cashShiftId));
        recalc(visit);
        return detail(visit, ShiftService.userId(user));
    }

    /** Гости ушли: оплаченный стол → уборка; стол без заказов закрывается сразу. */
    @Transactional
    public VisitDetail release(Long id, Jwt user) {
        TableVisit visit = lockOwnHall(id);
        if (visit.getStatus() == VisitStatus.OPEN && liveOrders(visit).isEmpty()) {
            visit.moveTo(VisitStatus.CLOSED, now());
        } else if (visit.getStatus() == VisitStatus.PAID) {
            visit.moveTo(VisitStatus.CLEANING, now());
        } else {
            throw new ConflictException("Стол ещё не оплачен");
        }
        audit.record("VISIT_RELEASE", "visit", id, Map.of("table", visit.getTableNumber()));
        return detail(visit, ShiftService.userId(user));
    }

    /**
     * «Подать курс» (R3b, ТЗ v1.0 §6.4): все подзаказы стола этого курса из {@code HELD} уходят на кухню ({@code NEW}).
     * Нечего подавать — 409. Блокировки: строка визита, затем заказы по возрастанию id (как в оплате стола).
     */
    @Transactional
    public VisitDetail fireCourse(Long id, int course, Jwt user) {
        if (course < 1 || course > 3) {
            throw new BadRequestException("Курс — от 1 до 3");
        }
        TableVisit visit = lockOwnHall(id);
        List<Long> held = liveOrders(visit).stream().sorted(Comparator.comparing(Order::getId))
                .flatMap(o -> o.getVenueOrders().stream())
                .filter(v -> v.getStatus() == VenueOrderStatus.HELD && v.getCourse() == course)
                .map(VenueOrder::getId).toList();
        if (held.isEmpty()) {
            throw new ConflictException("Курс " + course + " уже подан или его нет");
        }
        held.forEach(venueOrderId -> statusService.release(venueOrderId, user.getSubject()));
        audit.record("COURSE_FIRE", "visit", id, Map.of("course", course, "venueOrders", held.size()));
        return detail(visit, ShiftService.userId(user));
    }

    /**
     * Пересадить гостей за другой стол (R2, ТЗ v1.0 §6.3): визит, его заказы и оплаты переезжают, номер стола у
     * заказов меняется (кухня и официант несут на новый стол). Стол занят — 409, объединяйте столы.
     * Порядок блокировок как в оформлении заказа: сначала столы (по ключу), потом строка визита.
     */
    @Transactional
    public VisitDetail moveTable(Long id, String tableQrToken, Jwt user) {
        if (tableQrToken == null || tableQrToken.isBlank()) {
            throw new BadRequestException("Укажите стол");
        }
        TableVisitRepository.Place current = visits.findPlace(id).orElseThrow(VisitService::notFound);
        guard.checkHall(current.getHallId());
        CoreClient.TablePublic target = core.table(tableQrToken.strip());
        guard.checkHall(target.hall().id());
        lockTables(tableKey(current.getHallId(), current.getTableNumber()), tableKey(target.hall().id(), target.number()));
        TableVisit visit = lockOwnHall(id);
        requireSameTable(visit, current);
        requireMovable(visit);
        String from = visit.getTableNumber();
        if (target.hall().id().equals(visit.getHallId()) && target.number().equals(from)) {
            throw new ConflictException("Гости уже за этим столом");
        }
        if (visits.findActive(target.hall().id(), target.number()).isPresent()) {
            throw new ConflictException("Стол " + target.number() + " занят: объедините столы");
        }
        visit.moveToTable(target.hall().id(), target.number());
        liveOrders(visit).forEach(o -> o.setTableNumber(target.number()));
        visits.flush();
        audit.record("VISIT_MOVE", "visit", id, Map.of("from", from, "to", target.number()));
        return detail(visit, ShiftService.userId(user));
    }

    /**
     * Объединить столы (R2): заказы стола {@code sourceId} переходят в визит {@code id} (один общий счёт), стол-источник
     * закрывается и освобождается. Оплаченное остаётся оплаченным; есть неоплаченное — общий стол снова «обслуживается».
     */
    @Transactional
    public VisitDetail merge(Long id, Long sourceId, Jwt user) {
        if (sourceId == null || sourceId.equals(id)) {
            throw new BadRequestException("Выберите другой стол для объединения");
        }
        TableVisitRepository.Place targetPeek = visits.findPlace(id).orElseThrow(VisitService::notFound);
        TableVisitRepository.Place sourcePeek = visits.findPlace(sourceId).orElseThrow(VisitService::notFound);
        guard.checkHall(targetPeek.getHallId());
        guard.checkHall(sourcePeek.getHallId());
        lockTables(tableKey(targetPeek.getHallId(), targetPeek.getTableNumber()),
                tableKey(sourcePeek.getHallId(), sourcePeek.getTableNumber()));
        // строки визитов — по возрастанию id, как заказы в оплате стола
        TableVisit first = lockOwnHall(Math.min(id, sourceId));
        TableVisit second = lockOwnHall(Math.max(id, sourceId));
        TableVisit visit = first.getId().equals(id) ? first : second;
        TableVisit source = first.getId().equals(id) ? second : first;
        requireSameTable(visit, targetPeek);
        requireSameTable(source, sourcePeek);
        requireMovable(visit);
        requireMovable(source);
        List<Order> moved = liveOrders(source);
        moved.forEach(o -> {
            o.setVisitId(visit.getId());
            o.setTableNumber(visit.getTableNumber());
        });
        visit.addGuests(source.getGuests());
        source.closeMerged(now());
        boolean unpaid = moved.stream().anyMatch(o -> o.getPaymentStatus() != PaymentStatus.PAID);
        if (unpaid && visit.getStatus() == VisitStatus.PAID) {
            visit.moveTo(VisitStatus.SERVING, now());
        } else if (!moved.isEmpty() && visit.getStatus() == VisitStatus.OPEN) {
            visit.moveTo(VisitStatus.SERVING, now());
        }
        visits.flush();
        recalc(visit);
        audit.record("VISIT_MERGE", "visit", id, Map.of("from", source.getTableNumber(), "fromVisit", sourceId,
                "orders", moved.size()));
        return detail(visit, ShiftService.userId(user));
    }

    /** Переносить и объединять можно только стол с гостями: после оплаты и ухода (уборка) — уже нет. */
    private static void requireMovable(TableVisit visit) {
        if (visit.getStatus() == VisitStatus.CLEANING || visit.getStatus() == VisitStatus.CLOSED) {
            throw new ConflictException("Стол " + visit.getTableNumber() + " уже освобождён");
        }
    }

    /** Стол пересадили, пока ждали блокировку: заблокирован уже не тот номер — пусть официант повторит. */
    private static void requireSameTable(TableVisit locked, TableVisitRepository.Place seen) {
        if (!locked.getTableNumber().equals(seen.getTableNumber()) || !locked.getHallId().equals(seen.getHallId())) {
            throw new ConflictException("Стол " + seen.getTableNumber() + " только что изменили: повторите");
        }
    }

    /** Блокировки двух столов всегда в одном порядке: два встречных переноса не ждут друг друга вечно. */
    private void lockTables(String a, String b) {
        dbLock.lock(a.compareTo(b) <= 0 ? a : b);
        if (!a.equals(b)) {
            dbLock.lock(a.compareTo(b) <= 0 ? b : a);
        }
    }

    /** R7: сумма и остаток визита для гостевого экрана. */
    @Transactional(readOnly = true)
    public VisitSummary summaryOf(TableVisit visit) {
        return summary(visit, ordersOf(List.of(visit.getId())).getOrDefault(visit.getId(), List.of()), null, null);
    }

    /** R6 «Зал»: активные столы зала для администратора (без «мой стол»). */
    @Transactional(readOnly = true)
    public List<VisitSummary> listHall(Long hallId) {
        List<TableVisit> active = visits.findActiveInHall(hallId);
        Map<Long, List<Order>> byVisit = ordersOf(active.stream().map(TableVisit::getId).toList());
        return active.stream().map(v -> summary(v, byVisit.getOrDefault(v.getId(), List.of()), null, null)).toList();
    }

    @Transactional
    public VisitDetail cleaned(Long id, Jwt user) {
        TableVisit visit = lockOwnHall(id);
        visit.moveTo(VisitStatus.CLOSED, now());
        audit.record("VISIT_CLOSE", "visit", id, Map.of("table", visit.getTableNumber()));
        return detail(visit, ShiftService.userId(user));
    }

    /**
     * Заказ зала (`DINE_IN`, не предзаказ) привязывается к визиту стола в транзакции оформления. Нет визита: официант
     * открывает его этим заказом (только на смене), кассир и гость оформляют заказ без визита, как раньше.
     */
    @Transactional
    public void attach(Order order, Jwt caller) {
        if (order.getHallId() == null || order.getTableNumber() == null) {
            return;
        }
        dbLock.lock(tableKey(order.getHallId(), order.getTableNumber()));
        TableVisit visit = visits.findActive(order.getHallId(), order.getTableNumber()).orElse(null);
        boolean waiter = caller != null && "WAITER".equals(caller.getClaimAsString("role"));
        if (visit == null) {
            if (!waiter) {
                return;
            }
            Long me = ShiftService.userId(caller);
            shifts.requireOnShift(me);
            visit = visits.saveAndFlush(new TableVisit(OrderService.newPublicToken(), order.getHallId(),
                    order.getTableNumber(), null, me, now()));
            audit.record("VISIT_OPEN", "visit", visit.getId(), Map.of("table", order.getTableNumber()));
        }
        if (visit.getStatus() == VisitStatus.CLEANING) {
            throw new ConflictException("Стол " + order.getTableNumber() + " убирают: дождитесь, пока его освободят");
        }
        if (visit.getStatus() != VisitStatus.SERVING) {
            visit.moveTo(VisitStatus.SERVING, now());
        }
        order.setVisitId(visit.getId());
    }

    /** Оплата или отмена заказа визита: все живые заказы оплачены → стол {@code PAID}. */
    @EventListener
    void onOrderChanged(OrderChangedEvent event) {
        orders.findById(event.orderId()).map(Order::getVisitId).flatMap(visits::findById).ifPresent(this::recalc);
    }

    private void recalc(TableVisit visit) {
        if (visit.getStatus() == VisitStatus.CLEANING || visit.getStatus() == VisitStatus.CLOSED) {
            return;
        }
        List<Order> live = liveOrders(visit);
        boolean allPaid = !live.isEmpty() && live.stream().allMatch(o -> o.getPaymentStatus() == PaymentStatus.PAID);
        if (allPaid && visit.getStatus() != VisitStatus.PAID) {
            visit.moveTo(VisitStatus.PAID, now());
        }
    }

    private TableVisit lockOwnHall(Long id) {
        TableVisit visit = visits.findForUpdate(id).orElseThrow(VisitService::notFound);
        guard.checkHall(visit.getHallId());
        return visit;
    }

    private List<Order> liveOrders(TableVisit visit) {
        return orders.findByVisitIds(List.of(visit.getId())).stream()
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED).toList();
    }

    private Map<Long, List<Order>> ordersOf(List<Long> visitIds) {
        if (visitIds.isEmpty()) {
            return Map.of();
        }
        return orders.findByVisitIds(visitIds).stream().collect(Collectors.groupingBy(Order::getVisitId));
    }

    private VisitDetail detail(TableVisit visit, Long me) {
        List<Order> all = ordersOf(List.of(visit.getId())).getOrDefault(visit.getId(), List.of());
        Map<Long, VenueAmount> byVenue = new LinkedHashMap<>();
        for (Order order : all) {
            if (order.getStatus() == OrderStatus.CANCELLED) {
                continue;
            }
            for (VenueOrder v : order.getVenueOrders()) {
                if (v.getStatus() == VenueOrderStatus.CANCELLED) {
                    continue;
                }
                byVenue.merge(v.getVenueId(),
                        new VenueAmount(v.getVenueId(), new LocalizedText(v.getVenueNameKg(), v.getVenueNameRu()),
                                v.getSubtotal()),
                        (a, b) -> new VenueAmount(a.venueId(), a.venueName(), a.amount().add(b.amount())));
            }
        }
        List<StaffOrderResponse> orderViews = all.stream().map(o -> StaffOrderResponse.from(o,
                numbers.format(o.getNumber()), payments.findLastIdByOrderId(o.getId()))).toList();
        return new VisitDetail(summary(visit, all, me, me == null ? null : shifts.coveredWaiters(me).get(visit.getWaiterId())), orderViews, List.copyOf(byVenue.values()));
    }

    private VisitSummary summary(TableVisit v, List<Order> all, Long me, String coverFor) {
        List<Order> live = all.stream().filter(o -> o.getStatus() != OrderStatus.CANCELLED).toList();
        BigDecimal zero = BigDecimal.ZERO.setScale(2);
        BigDecimal total = live.stream().map(Order::amountDue).reduce(zero, BigDecimal::add);
        // R4a: у неоплаченного заказа часть уже могли внести — остаток за вычетом частичных оплат
        Map<Long, BigDecimal> paid = paidNet(live.stream().filter(o -> o.getPaymentStatus() != PaymentStatus.PAID)
                .map(Order::getId).toList());
        BigDecimal due = live.stream().filter(o -> o.getPaymentStatus() != PaymentStatus.PAID)
                .map(o -> o.amountDue().subtract(paid.getOrDefault(o.getId(), zero)).max(zero))
                .reduce(zero, BigDecimal::add);
        return new VisitSummary(v.getId(), v.getTableNumber(), v.getHallId(), v.getGuests(), v.getWaiterId(),
                Objects.equals(v.getWaiterId(), me), coverFor, v.getStatus(), v.getOpenedAt(), v.getBillRequestedAt(),
                v.getPaidAt(), live.size(), total, due);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    public static String tableKey(Long hallId, String number) {
        return "visit:" + hallId + ":" + number;
    }

    private static NotFoundException notFound() {
        return new NotFoundException("Стол не найден");
    }
}
