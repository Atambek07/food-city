package kg.foodcity.order.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import kg.foodcity.order.audit.AuditService;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.ForbiddenException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.error.ServiceUnavailableException;
import kg.foodcity.order.common.ws.PaymentTopicAccess;
import kg.foodcity.order.common.ws.WsEvent;
import kg.foodcity.order.order.DbLock;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.OrderStatus;
import kg.foodcity.order.order.OrderStatusService;
import kg.foodcity.order.order.PaymentMethod;
import kg.foodcity.order.order.PaymentStatus;
import kg.foodcity.order.order.VenueOrder;
import kg.foodcity.order.order.VenueOrderStatus;
import kg.foodcity.order.order.VenueOrdersCancelled;
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Оплата (ТЗ §6.7, §10, flows.md поток 2): платёж онлайн-заказа, callback банка, автоотмена неоплаченных,
 * возврат при отмене, депозит брони.
 * <p>
 * <b>Блокировки.</b> Везде один порядок: сначала строка заказа ({@code orders FOR UPDATE}, как в
 * OrderStatusService), потом строки его платежей. Поэтому callback, автоотмена и отмена одного заказа идут по
 * очереди и не блокируют друг друга навечно: оплата «в ту же секунду», что автоотмена, либо успевает первой (и
 * автоотмена видит оплаченный заказ), либо приходит в отменённый заказ и сразу возвращается.
 */
@Service
public class PaymentService implements PaymentTopicAccess {

    /** Callback старше 5 минут отклоняется: перехваченный запрос нельзя повторить позже (решение 2026-12-22). */
    static final Duration CALLBACK_MAX_AGE = Duration.ofMinutes(5);

    static final String EXPIRED_REASON = "Не оплачен вовремя";

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    /** Тело callback банка (схема {@code BankCallback} в order.yaml). */
    record BankCallback(String bankPaymentId, String merchantRef, BigDecimal amount, Payment.Status status,
            OffsetDateTime timestamp) {
    }

    private final PaymentRepository payments;
    private final OrderRepository orders;
    private final OrderStatusService statusService;
    private final SettingService settings;
    private final DbLock dbLock;
    private final ApplicationEventPublisher events;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final Map<Payment.Provider, PaymentProvider> providers = new EnumMap<>(Payment.Provider.class);

    private final AuditService audit;

    public PaymentService(PaymentRepository payments, OrderRepository orders, OrderStatusService statusService,
            SettingService settings, DbLock dbLock, ApplicationEventPublisher events, ObjectMapper objectMapper,
            Clock clock, PlatformTransactionManager txManager, List<PaymentProvider> providerList, AuditService audit) {
        this.audit = audit;
        this.payments = payments;
        this.orders = orders;
        this.statusService = statusService;
        this.settings = settings;
        this.dbLock = dbLock;
        this.events = events;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        providerList.forEach(p -> providers.put(p.type(), p));
    }

    // ───────────── платёж заказа ─────────────

    /**
     * Онлайн-заказ только что создан (в транзакции оформления): платёж {@code PENDING} в учебном банке.
     * Банк недоступен — заказ не создаётся (503).
     */
    @Transactional
    public Payment createForOrder(Order order) {
        if (order.getTotal().signum() == 0) {
            // платить нечего (весь заказ закрыт депозитом брони) — сразу на кухню
            statusService.markPaid(order.getId(), OrderStatusService.SYSTEM);
            return null;
        }
        Payment payment = payments.saveAndFlush(
                new Payment(order.getId(), null, Payment.Provider.TRAINING_BANK, order.getTotal(), now()));
        payment.setProviderRef(provider(Payment.Provider.TRAINING_BANK).createPayment(payment));
        order.setPaymentStatus(PaymentStatus.PENDING);
        return payment;
    }

    /** Новый платёж после «Отклонить» в банке: заказ ждёт оплаты до автоотмены (решение AT-00 №15). */
    @Transactional
    public PaymentResponse retry(String orderToken) {
        Long orderId = orders.findIdByPublicToken(orderToken)
                .orElseThrow(() -> new NotFoundException("Заказ не найден"));
        Order order = lockOrder(orderId);
        if (order.getPaymentMethod() != PaymentMethod.ONLINE || order.getStatus() != OrderStatus.AWAITING_PAYMENT) {
            throw new ConflictException("Заказ не ждёт онлайн-оплаты");
        }
        boolean open = payments.findByOrderIdForUpdate(orderId).stream()
                .anyMatch(p -> p.getStatus() == Payment.Status.PENDING || p.getStatus() == Payment.Status.PAID);
        if (open) {
            throw new ConflictException("Платёж уже создан: оплатите его");
        }
        return PaymentResponse.from(createForOrder(order));
    }

    /** Платёж заказа по id и секретному токену заказа (решение AT-03 №13): без верного токена — 404. */
    @Transactional(readOnly = true)
    public PaymentResponse get(Long id, String orderToken) {
        return payments.findById(id)
                .filter(p -> tokenMatches(p, orderToken))
                .map(PaymentResponse::from)
                .orElseThrow(() -> new NotFoundException("Платёж не найден"));
    }

    /** Подписка на {@code /topic/payments/{id}} — по тому же правилу, что {@link #get}. */
    @Override
    @Transactional(readOnly = true)
    public boolean canSubscribe(long paymentId, String orderToken) {
        return payments.findById(paymentId).filter(p -> tokenMatches(p, orderToken)).isPresent();
    }

    /**
     * Платёж заказа — с publicToken заказа, депозит брони — с токеном брони, который core передал при создании
     * (AT-10c). Сравнение за постоянное время.
     */
    private boolean tokenMatches(Payment payment, String orderToken) {
        if (orderToken == null) {
            return false;
        }
        if (payment.getReservationId() != null) {
            return payment.getAccessToken() != null && MessageDigest.isEqual(
                    payment.getAccessToken().getBytes(StandardCharsets.UTF_8), orderToken.getBytes(StandardCharsets.UTF_8));
        }
        if (payment.getOrderId() == null) {
            return false;
        }
        return orders.findById(payment.getOrderId())
                .map(o -> MessageDigest.isEqual(o.getPublicToken().getBytes(StandardCharsets.UTF_8),
                        orderToken.getBytes(StandardCharsets.UTF_8)))
                .orElse(false);
    }

    // ───────────── оплата на месте (официант, касса) ─────────────

    /**
     * «Оплачено» у стола или на кассе (ТЗ §3, С6а, С7): платёж провайдера {@code CASH} со способом и сотрудником
     * (решения AT-00 №12 и «Оплачено у официанта и кассира»), подзаказы — дальше по state machine. Отмена такого
     * заказа потом возвращает деньги тем же путём, что онлайн ({@link #onVenueOrdersCancelled}).
     * <p>
     * Повтор того же нажатия — 200 без изменений. Заказ уже оплачен другим способом (в том числе онлайн, callback
     * успел раньше) — 409: сотрудник не должен брать деньги второй раз. Онлайн-платёж ещё ждёт, а гость платит на
     * месте — ждущий платёж закрывается ({@code EXPIRED}); если банк всё же спишет деньги, callback их сразу вернёт
     * ({@link #onPaid}). Всё под блокировкой заказа, как callback, поэтому гонка с онлайн-оплатой безопасна.
     */
    @Transactional
    public Order markPaidOnSite(Long orderId, Payment.Method method, String staffId, Long cashShiftId) {
        if (method == null || method == Payment.Method.ONLINE || method == Payment.Method.AGGREGATOR) {
            throw new BadRequestException("Способ оплаты на месте: CASH, CARD или QR");
        }
        Order order = lockOrder(orderId);
        List<Payment> existing = payments.findByOrderIdForUpdate(orderId);
        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            Payment paid = existing.stream().filter(p -> p.getStatus() == Payment.Status.PAID).findFirst().orElse(null);
            // paid == null: платить было нечего (amountDue = 0), платежа нет — повтор тоже идемпотентен
            if (paid == null || paid.getProvider() == Payment.Provider.CASH && paid.getMethod() == method) {
                return order;
            }
            throw new ConflictException(paid != null && paid.getMethod() == Payment.Method.ONLINE
                    ? "Заказ уже оплачен онлайн: деньги не берите"
                    : "Заказ уже оплачен: " + paid.getMethod());
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new ConflictException("Заказ отменён");
        }
        existing.stream().filter(p -> p.getStatus() == Payment.Status.PENDING)
                .forEach(p -> change(p, Payment.Status.EXPIRED));
        // R4a: часть уже могли оплатить (другой гость, другой способ) — берём остаток
        BigDecimal amount = order.amountDue().subtract(paidNet(existing));
        // платить нечего (всё отменено до оплаты или закрыто депозитом) — платежа нет, CHECK amount > 0
        if (amount.signum() > 0) {
            change(payments.save(Payment.onSite(orderId, amount, method, staffId, now(), cashShiftId)), Payment.Status.PAID);
            audit.record("PAYMENT_ON_SITE", "order", orderId, Map.of("method", method.name(), "amount", amount.toPlainString()));
        }
        statusService.markPaid(orderId, staffId);
        return order;
    }

    /**
     * Часть оплаты на месте (R4a, ТЗ v1.0 §6.7): принять до {@code amount} сом в счёт заказа, не больше его остатка.
     * Возвращает, сколько зачтено (0 — заказ уже оплачен). Остаток закрыт — заказ {@code PAID}. Под блокировкой заказа:
     * два кассира одновременно не переплатят. {@code idempotencyKey} — ключ запроса оплаты стола (повтор → 0).
     */
    @Transactional
    public BigDecimal payOnSitePart(Long orderId, Payment.Method method, BigDecimal amount, String staffId,
            Long cashShiftId, String idempotencyKey) {
        if (method == null || method == Payment.Method.ONLINE || method == Payment.Method.AGGREGATOR) {
            throw new BadRequestException("Способ оплаты на месте: CASH, CARD или QR");
        }
        Order order = lockOrder(orderId);
        List<Payment> existing = payments.findByOrderIdForUpdate(orderId);
        if (order.getPaymentStatus() == PaymentStatus.PAID
                || existing.stream().anyMatch(p -> idempotencyKey.equals(p.getIdempotencyKey()))) {
            return BigDecimal.ZERO.setScale(2);
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new ConflictException("Заказ отменён");
        }
        BigDecimal paid = paidNet(existing);
        BigDecimal take = amount.min(order.amountDue().subtract(paid));
        if (take.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        existing.stream().filter(p -> p.getStatus() == Payment.Status.PENDING)
                .forEach(p -> change(p, Payment.Status.EXPIRED));
        change(payments.save(Payment.onSite(orderId, take, method, staffId, now(), cashShiftId, idempotencyKey)), Payment.Status.PAID);
        audit.record("PAYMENT_ON_SITE", "order", orderId, Map.of("method", method.name(), "amount", take.toPlainString()));
        if (paid.add(take).compareTo(order.amountDue()) >= 0) {
            statusService.markPaid(orderId, staffId);
        }
        return take;
    }

    /** Сколько по заказу уже оплачено: PAID-платежи за вычетом возвратов. */
    public void recordAggregator(Order order, String cashier) {
        change(payments.save(Payment.onSite(order.getId(), order.getTotal(), Payment.Method.AGGREGATOR,
                cashier, now(), null)), Payment.Status.PAID);
    }

    private static BigDecimal paidNet(List<Payment> list) {
        return list.stream().filter(p -> p.getStatus() == Payment.Status.PAID).map(Payment::refundable)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    // ───────────── callback банка ─────────────

    /**
     * Результат от банка. Неверная подпись или устаревший callback — 403. Повтор уже учтённого результата ничего
     * не меняет (200): платёж читается под блокировкой, второй из двух одновременных callback видит {@code PAID}.
     */
    @Transactional
    public void handleCallback(byte[] body, String signature) {
        PaymentProvider bank = providers.get(Payment.Provider.TRAINING_BANK);
        if (bank == null || !bank.verifyCallback(body, signature)) {
            throw new ForbiddenException("Неверная подпись callback");
        }
        BankCallback callback = parse(body);
        if (Duration.between(callback.timestamp(), now()).abs().compareTo(CALLBACK_MAX_AGE) > 0) {
            throw new ForbiddenException("Callback устарел");
        }
        long paymentId = parseId(callback.merchantRef());
        Long orderId = payments.findOrderIdOrZero(paymentId)
                .orElseThrow(() -> new NotFoundException("Платёж не найден"));
        Order order = orderId == 0 ? null : lockOrder(orderId);
        Payment payment = payments.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new NotFoundException("Платёж не найден"));
        if (payment.getProvider() != Payment.Provider.TRAINING_BANK
                || !Objects.equals(callback.bankPaymentId(), payment.getProviderRef())
                || callback.amount().compareTo(payment.getAmount()) != 0) {
            throw new BadRequestException("Callback не совпадает с платежом");
        }
        switch (callback.status()) {
            case PAID -> onPaid(payment, order);
            case FAILED -> onFailed(payment, order);
            default -> throw new BadRequestException("Неизвестный результат платежа: " + callback.status());
        }
    }

    private void onPaid(Payment payment, Order order) {
        switch (payment.getStatus()) {
            case PENDING -> {
                payment.setPaidAt(now());
                change(payment, Payment.Status.PAID);
                if (order != null) {
                    statusService.markPaid(order.getId(), OrderStatusService.SYSTEM);
                    // подзаказ отменили до оплаты, а банк списал полную сумму — его часть сразу возвращается
                    refund(payment, cancelledSubtotal(order, v -> true).min(payment.refundable()));
                }
            }
            case EXPIRED, FAILED -> {
                // деньги пришли, когда заказ уже отменён по таймауту: вернуть сразу и только один раз
                if (payment.getRefundedAmount().signum() == 0) {
                    provider(payment.getProvider()).refund(payment, payment.getAmount());
                    payment.addRefund(payment.getAmount());
                    log.warn("Оплата закрытого платежа {} ({}): деньги возвращены", payment.getId(), payment.getStatus());
                }
            }
            default -> {
                // PAID, REFUNDED: повторный callback, состояние уже учтено
            }
        }
    }

    private void onFailed(Payment payment, Order order) {
        if (payment.getStatus() != Payment.Status.PENDING) {
            return;
        }
        change(payment, Payment.Status.FAILED);
        if (order != null) {
            order.setPaymentStatus(PaymentStatus.UNPAID);
        }
    }

    private BankCallback parse(byte[] body) {
        BankCallback callback;
        try {
            callback = objectMapper.readValue(body, BankCallback.class);
        } catch (IOException e) {
            throw new BadRequestException("Тело callback не разбирается");
        }
        if (callback.bankPaymentId() == null || callback.merchantRef() == null || callback.amount() == null
                || callback.status() == null || callback.timestamp() == null) {
            throw new BadRequestException("В callback не хватает полей");
        }
        return callback;
    }

    private static long parseId(String merchantRef) {
        try {
            return Long.parseLong(merchantRef);
        } catch (NumberFormatException e) {
            throw new BadRequestException("merchantRef не id платежа");
        }
    }

    // ───────────── автоотмена ─────────────

    /**
     * Онлайн-заказ не оплачен за ⚠ {@code payment.online.timeout} → ждущие подзаказы отменяются, платёж
     * {@code EXPIRED} (ТЗ §6.7, §10). Каждый заказ — своя транзакция: сбой одного не мешает остальным. Повторный
     * или параллельный запуск безопасен: заказ перепроверяется под блокировкой.
     */
    @Scheduled(fixedDelayString = "${app.payment.expiry-check-delay:PT1M}")
    public void expireUnpaidOrders() {
        OffsetDateTime cutoff = now().minus(settings.getDuration(SettingKey.PAYMENT_ONLINE_TIMEOUT));
        for (Long orderId : payments.findUnpaidOnlineOrderIds(cutoff)) {
            try {
                tx.executeWithoutResult(status -> expire(orderId, cutoff));
            } catch (RuntimeException e) {
                log.error("Автоотмена заказа {} не удалась, повторим при следующем запуске", orderId, e);
            }
        }
    }

    private void expire(Long orderId, OffsetDateTime cutoff) {
        Order order = lockOrder(orderId);
        // пока ждали блокировку, заказ могли оплатить или отменить
        if (order.getStatus() != OrderStatus.AWAITING_PAYMENT || order.getPaymentStatus() == PaymentStatus.PAID
                || !order.getCreatedAt().isBefore(cutoff)) {
            return;
        }
        order.getVenueOrders().stream()
                .filter(v -> v.getStatus() == VenueOrderStatus.AWAITING_PAYMENT)
                .map(VenueOrder::getId)
                .toList()
                .forEach(id -> statusService.cancel(id, EXPIRED_REASON, OrderStatusService.SYSTEM));
    }

    // ───────────── возврат при отмене ─────────────

    /**
     * Подзаказы отменены (гость, кухня, касса, автоотмена) — в той же транзакции, заказ уже заблокирован.
     * Заказ отменён целиком: ждущий платёж {@code EXPIRED}, оплаченный возвращается полностью (с доставкой).
     * Частичная отмена оплаченного заказа возвращает только сумму отменённых подзаказов (ТЗ §10, решение №17).
     */
    @EventListener
    public void onVenueOrdersCancelled(VenueOrdersCancelled event) {
        Order order = orders.findById(event.orderId())
                .orElseThrow(() -> new NotFoundException("Заказ не найден"));
        boolean whole = order.getStatus() == OrderStatus.CANCELLED;
        List<Payment> list = payments.findByOrderIdForUpdate(order.getId());
        // R4a: платежей может быть несколько (частичная оплата) — возвращаем только переплату сверх нового остатка,
        // начиная с последних платежей. Один платёж — то же, что раньше: сумма отменённых подзаказов.
        BigDecimal overpaid = paidNet(list).subtract(whole ? BigDecimal.ZERO : order.amountDue());
        boolean refunded = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            Payment payment = list.get(i);
            if (whole && payment.getStatus() == Payment.Status.PENDING) {
                change(payment, Payment.Status.EXPIRED);
            }
            if (payment.getStatus() == Payment.Status.PAID && overpaid.signum() > 0) {
                BigDecimal part = overpaid.min(payment.refundable());
                refund(payment, part);
                overpaid = overpaid.subtract(part);
                refunded = true;
            }
        }
        // частично оплаченный заказ: после отмены подзаказа оплаченного может хватить на весь остаток
        if (!whole && order.getPaymentStatus() == PaymentStatus.UNPAID && order.amountDue().signum() > 0
                && paidNet(list).compareTo(order.amountDue()) >= 0) {
            statusService.markPaid(order.getId(), OrderStatusService.SYSTEM);
        }
        if (refunded && whole) {
            order.setPaymentStatus(PaymentStatus.REFUNDED);
        } else if (whole && order.getPaymentStatus() == PaymentStatus.PENDING) {
            order.setPaymentStatus(PaymentStatus.UNPAID);
        }
    }

    private static BigDecimal cancelledSubtotal(Order order, Predicate<VenueOrder> filter) {
        return order.getVenueOrders().stream()
                .filter(v -> v.getStatus() == VenueOrderStatus.CANCELLED)
                .filter(filter)
                .map(VenueOrder::getSubtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private void refund(Payment payment, BigDecimal amount) {
        if (amount.signum() <= 0) {
            return;
        }
        if (payment.getMethod() != Payment.Method.AGGREGATOR) {
            provider(payment.getProvider()).refund(payment, amount);
        }
        payment.addRefund(amount);
        if (payment.refundable().signum() == 0) {
            change(payment, Payment.Status.REFUNDED);
        }
    }

    // ───────────── депозит брони (core → order) ─────────────

    /** Результат {@link #createDeposit}: платёж и признак «создан сейчас» (201) или «повтор» (200). */
    public record DepositResult(PaymentResponse payment, boolean created) {
    }

    /**
     * Платёж депозита брони в учебном банке (решение 2026-12-21). Повтор запроса core по той же брони, пока
     * платёж ждёт оплаты или оплачен: с той же суммой — тот же платёж, с другой — 409 (второй депозит не создаётся).
     */
    @Transactional
    public DepositResult createDeposit(Long reservationId, BigDecimal amount, String reservationToken) {
        dbLock.lock("deposit:" + reservationId);
        var existing = payments.findOpenDeposit(reservationId);
        if (existing.isPresent()) {
            if (existing.get().getAmount().compareTo(amount) != 0) {
                throw new ConflictException("По этой брони уже есть депозит на другую сумму");
            }
            if (existing.get().getAccessToken() == null) {
                existing.get().setAccessToken(reservationToken); // платёж создан до V8 или первый ответ потерялся
            }
            return new DepositResult(PaymentResponse.from(existing.get()), false);
        }
        Payment payment = payments.saveAndFlush(
                new Payment(null, reservationId, Payment.Provider.TRAINING_BANK, amount, now()));
        payment.setAccessToken(reservationToken);
        payment.setProviderRef(provider(Payment.Provider.TRAINING_BANK).createPayment(payment));
        return new DepositResult(PaymentResponse.from(payment), true);
    }

    /** Возврат депозита при отмене брони раньше срока (решает core): {@code PAID → REFUNDED}; повтор — тот же ответ. */
    @Transactional
    public PaymentResponse refundDeposit(Long paymentId) {
        Payment payment = lockDeposit(paymentId);
        if (payment.getStatus() == Payment.Status.REFUNDED) {
            return PaymentResponse.from(payment);
        }
        if (payment.getStatus() != Payment.Status.PAID) {
            throw new ConflictException("Депозит в статусе " + payment.getStatus() + ", вернуть нельзя");
        }
        refund(payment, payment.refundable());
        return PaymentResponse.from(payment);
    }

    /**
     * Аннулировать неоплаченный депозит (core откатил бронь, AT-10b): {@code PENDING → EXPIRED}; уже
     * {@code EXPIRED}/{@code FAILED} — тот же ответ. Оплаченный — 409 (core вызывает refund). Если банк позже всё же
     * спишет деньги, callback их сразу вернёт ({@link #onPaid}, ветка EXPIRED).
     */
    @Transactional
    public PaymentResponse cancelDeposit(Long paymentId) {
        Payment payment = lockDeposit(paymentId);
        switch (payment.getStatus()) {
            case PENDING -> change(payment, Payment.Status.EXPIRED);
            case EXPIRED, FAILED -> {
                // повтор: уже закрыт
            }
            default -> throw new ConflictException("Депозит в статусе " + payment.getStatus() + ": нужен возврат");
        }
        return PaymentResponse.from(payment);
    }

    /** core принял оплату депозита (204): больше не сообщать. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markDepositNotified(Long paymentId) {
        lockDeposit(paymentId).setDepositNotifiedAt(now());
    }

    /**
     * core отказал (409: бронь уже отменена или платёж не её) — деньги гостю возвращаются сразу, как поздняя оплата
     * (AT-06). Повтор безопасен: возвращается только остаток.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void refundRejectedDeposit(Long paymentId) {
        Payment payment = lockDeposit(paymentId);
        if (payment.getStatus() == Payment.Status.PAID) {
            refund(payment, payment.refundable());
            log.warn("Депозит {} брони {} отклонён core: деньги возвращены", paymentId, payment.getReservationId());
        }
        payment.setDepositNotifiedAt(now());
    }

    /** После стольких неудачных попыток deposit-paid — один громкий лог «нужен человек»; повторы не прекращаются. */
    static final int DEPOSIT_NOTIFY_MAX_ATTEMPTS = 60;

    /** Пауза перед следующей попыткой после {@code attempts} неудачных: 1, 2, 5, 10, 30 мин, далее 60. */
    static Duration depositNotifyBackoff(int attempts) {
        int[] minutes = {1, 2, 5, 10, 30};
        return Duration.ofMinutes(attempts <= minutes.length ? minutes[attempts - 1] : 60);
    }

    /**
     * core не ответил или ответил не так: следующая попытка по бэкоффу, бесконечно (деньги важнее, решение
     * оркестратора). На 60-й попытке — {@code deposit_notify_failed_at} и единственный {@code log.error}.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDepositNotifyFailure(Long paymentId) {
        Payment payment = lockDeposit(paymentId);
        if (payment.getDepositNotifiedAt() != null) {
            return;
        }
        int attempts = payment.getDepositNotifyAttempts() + 1;
        payment.recordDepositNotifyFailure(now().plus(depositNotifyBackoff(attempts)));
        if (attempts >= DEPOSIT_NOTIFY_MAX_ATTEMPTS && payment.getDepositNotifyFailedAt() == null) {
            payment.markDepositNotifyFailed(now());
            log.error("Депозит {} брони {}: core не принял deposit-paid за {} попыток — нужен человек (повторы раз в час "
                    + "продолжаются)", paymentId, payment.getReservationId(), attempts);
        }
    }

    private Payment lockDeposit(Long paymentId) {
        return payments.findByIdForUpdate(paymentId)
                .filter(p -> p.getReservationId() != null)
                .orElseThrow(() -> new NotFoundException("Платёж депозита не найден"));
    }

    // ───────────── общее ─────────────

    /**
     * Смена статуса + события. {@link WsEvent} в {@code /topic/payments/{id}} уходит после коммита (WsPublisher),
     * при откате — никуда; тело — тот же {@code Payment}, что {@code GET /api/payments/{id}}. Платёж депозита в
     * топик не шлётся: подписаться на него нельзя (его показывает core).
     */
    private void change(Payment payment, Payment.Status status) {
        payment.setStatus(status);
        events.publishEvent(new PaymentStatusChanged(payment.getId(), payment.getOrderId(), payment.getReservationId(),
                status));
        if (payment.getOrderId() != null) {
            events.publishEvent(new WsEvent("/topic/payments/" + payment.getId(), PaymentResponse.from(payment)));
        }
    }

    private PaymentProvider provider(Payment.Provider type) {
        PaymentProvider provider = providers.get(type);
        if (provider == null) {
            throw new ServiceUnavailableException("Онлайн-оплата сейчас недоступна");
        }
        return provider;
    }

    /** Первая загрузка заказа в транзакции — сразу с блокировкой (правило OrderStatusService#lockOrder). */
    private Order lockOrder(Long orderId) {
        return orders.findByIdForUpdate(orderId).orElseThrow(() -> new NotFoundException("Заказ не найден"));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
