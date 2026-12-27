package kg.foodcity.order.cashier;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import kg.foodcity.order.audit.AuditService;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.payment.Payment;
import kg.foodcity.order.payment.PaymentRepository;
import kg.foodcity.order.shift.ShiftService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Кассовая смена (ТЗ v1.0 §6.7, §9, R4b): открытие с остатком, внесения/изъятия с причиной, закрытие с
 * пересчитанной суммой и расхождением. Наличные кассир принимает только в открытой смене.
 * Ожидается в кассе = остаток + наличные, легшие в смену (кассира и официантов, V25) + внесения − изъятия.
 * Официант наличные у себя не держит: несёт деньги в кассу и берёт там сдачу (владелец 27.12), поэтому его
 * наличный платёж привязан к открытой кассе — единственной или выбранной.
 * shortcut: возврат наличных уменьшает выручку смены, в которой был платёж, а не смены возврата — точнее станет,
 * когда у возврата появится своё время и кассир (сейчас платёж хранит только сумму возврата).
 */
@Service
public class CashShiftService {

    private static final BigDecimal MAX_AMOUNT = new BigDecimal("10000000");

    private final CashShiftRepository shifts;
    private final CashMovementRepository movements;
    private final PaymentRepository payments;
    private final AuditService audit;
    private final Clock clock;

    public CashShiftService(CashShiftRepository shifts, CashMovementRepository movements, PaymentRepository payments,
            AuditService audit, Clock clock) {
        this.shifts = shifts;
        this.movements = movements;
        this.payments = payments;
        this.audit = audit;
        this.clock = clock;
    }

    public record MovementView(Long id, CashMovement.Type type, BigDecimal amount, String reason,
            OffsetDateTime createdAt) {
    }

    /** Отчёт смены: у открытой {@code counted} и {@code discrepancy} — null; расхождение = факт − расчёт. */
    public record ShiftReport(Long id, Long cashierId, String cashierName, OffsetDateTime openedAt, OffsetDateTime closedAt,
            BigDecimal openingFloat, BigDecimal cashSales, BigDecimal cardSales, BigDecimal qrSales, BigDecimal cashIn,
            BigDecimal cashOut, BigDecimal expected, BigDecimal counted, BigDecimal discrepancy,
            List<MovementView> movements) {
    }

    public record Current(ShiftReport current, List<ShiftReport> recent) {
    }

    /** Открытая касса для выбора официантом. */
    public record OpenRegister(Long id, Long cashierId, String cashierName) {
    }

    @Transactional(readOnly = true)
    public List<OpenRegister> openRegisters() {
        return shifts.findByClosedAtIsNullOrderById().stream()
                .map(s -> new OpenRegister(s.getId(), s.getCashierId(), s.getCashierName())).toList();
    }

    @Transactional(readOnly = true)
    public Current mine(Jwt user) {
        List<CashShift> list = shifts.findTop10ByCashierIdOrderByOpenedAtDesc(ShiftService.userId(user));
        List<ShiftReport> reports = list.stream().map(this::report).toList();
        ShiftReport current = reports.stream().filter(r -> r.closedAt() == null).findFirst().orElse(null);
        return new Current(current, reports);
    }

    @Transactional
    public ShiftReport open(Jwt user, BigDecimal openingFloat) {
        BigDecimal amount = money(openingFloat, true);
        Long cashierId = ShiftService.userId(user);
        if (shifts.findOpen(cashierId).isPresent()) {
            throw new ConflictException("Кассовая смена уже открыта");
        }
        String name = user.getClaimAsString("name");
        CashShift shift = new CashShift(cashierId, name == null ? null : name.substring(0, Math.min(name.length(), 100)),
                amount, now());
        try {
            shifts.saveAndFlush(shift);
        } catch (DataIntegrityViolationException e) {
            // гонка двух «Открыть смену»: второй упирается в UNIQUE cash_shift_open_uk
            throw new ConflictException("Кассовая смена уже открыта");
        }
        audit.record("CASH_SHIFT_OPEN", "cash_shift", shift.getId(), Map.of("openingFloat", amount));
        return report(shift);
    }

    @Transactional
    public ShiftReport move(Jwt user, CashMovement.Type type, BigDecimal value, String reason) {
        if (type == null) {
            throw new BadRequestException("Укажите type: IN или OUT");
        }
        BigDecimal amount = money(value, false);
        String why = reason == null ? "" : reason.strip();
        if (why.isEmpty() || why.length() > 200) {
            throw new BadRequestException("Укажите причину (до 200 символов)");
        }
        CashShift shift = openForUpdate(user);
        if (type == CashMovement.Type.OUT && amount.compareTo(report(shift).expected()) > 0) {
            throw new ConflictException("В кассе нет столько наличных");
        }
        CashMovement movement = movements.save(new CashMovement(shift.getId(), type, amount, why, now()));
        audit.record("CASH_" + type, "cash_shift", shift.getId(),
                Map.of("movementId", movement.getId(), "amount", amount, "reason", why));
        return report(shift);
    }

    @Transactional
    public ShiftReport close(Jwt user, BigDecimal countedValue) {
        BigDecimal counted = money(countedValue, true);
        CashShift shift = openForUpdate(user);
        OffsetDateTime now = now();
        BigDecimal expected = report(shift, now).expected();
        shift.close(expected, counted, now);
        ShiftReport report = report(shift);
        audit.record("CASH_SHIFT_CLOSE", "cash_shift", shift.getId(),
                Map.of("expected", expected, "counted", counted, "discrepancy", report.discrepancy()));
        return report;
    }

    /** Приём наличных кассиром — только в открытой смене (ТЗ §6.7); иначе 409. Возвращает id смены. */
    @Transactional(readOnly = true)
    public Long requireOpen(String cashierId) {
        Long id;
        try {
            id = Long.valueOf(cashierId);
        } catch (NumberFormatException e) {
            throw new ConflictException("Откройте кассовую смену");
        }
        return shifts.findOpenForShare(id).orElseThrow(() -> new ConflictException("Откройте кассовую смену")).getId();
    }

    /**
     * Касса для наличных официанта: выбранная (должна быть открыта) или единственная открытая. Касс нет — 409,
     * открыто несколько и не выбрано — 400.
     */
    @Transactional(readOnly = true)
    public Long forStaff(Long requested) {
        if (requested != null) {
            return shifts.findOpenByIdForShare(requested)
                    .orElseThrow(() -> new ConflictException("Эта касса закрыта: выберите другую")).getId();
        }
        List<CashShift> open = shifts.findAllOpenForShare();
        if (open.isEmpty()) {
            throw new ConflictException("Касса закрыта: наличные не принимаются");
        }
        if (open.size() > 1) {
            throw new BadRequestException("Открыто несколько касс: выберите, куда отнесли деньги");
        }
        return open.getFirst().getId();
    }

    private CashShift openForUpdate(Jwt user) {
        return shifts.findOpenForUpdate(ShiftService.userId(user))
                .orElseThrow(() -> new ConflictException("Кассовая смена не открыта"));
    }

    private ShiftReport report(CashShift shift) {
        return report(shift, shift.getClosedAt() != null ? shift.getClosedAt() : now());
    }

    private ShiftReport report(CashShift shift, OffsetDateTime until) {
        Map<Payment.Method, BigDecimal> sales = new EnumMap<>(Payment.Method.class);
        // карта и QR — платежи самого кассира за время смены; граница «до» включительно
        for (Object[] row : payments.salesByMethod(shift.getCashierId().toString(), shift.getOpenedAt(),
                until.plusNanos(1000))) {
            if (row[0] != null) {
                sales.put((Payment.Method) row[0], (BigDecimal) row[1]);
            }
        }
        List<CashMovement> own = movements.findByShiftIdOrderById(shift.getId());
        BigDecimal in = sum(own, CashMovement.Type.IN);
        BigDecimal out = sum(own, CashMovement.Type.OUT);
        BigDecimal cash = scale(payments.cashByShift(shift.getId()));
        BigDecimal expected = shift.getExpected() != null ? shift.getExpected()
                : scale(shift.getOpeningFloat().add(cash).add(in).subtract(out));
        BigDecimal discrepancy = shift.getCounted() == null ? null : scale(shift.getCounted().subtract(expected));
        return new ShiftReport(shift.getId(), shift.getCashierId(), shift.getCashierName(), shift.getOpenedAt(), shift.getClosedAt(),
                scale(shift.getOpeningFloat()), cash, scale(sales.getOrDefault(Payment.Method.CARD, BigDecimal.ZERO)),
                scale(sales.getOrDefault(Payment.Method.QR, BigDecimal.ZERO)), in, out, expected,
                shift.getCounted() == null ? null : scale(shift.getCounted()), discrepancy,
                own.stream().map(m -> new MovementView(m.getId(), m.getType(), scale(m.getAmount()), m.getReason(),
                        m.getCreatedAt())).toList());
    }

    private static BigDecimal sum(List<CashMovement> list, CashMovement.Type type) {
        return scale(list.stream().filter(m -> m.getType() == type).map(CashMovement::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    /** Сумма в сомах: не null, не отрицательная (ноль — только где разрешён), не больше 2 знаков. */
    private static BigDecimal money(BigDecimal value, boolean zeroAllowed) {
        if (value == null || value.signum() < 0 || (!zeroAllowed && value.signum() == 0)
                || value.compareTo(MAX_AMOUNT) >= 0 || value.stripTrailingZeros().scale() > 2) {
            throw new BadRequestException(zeroAllowed ? "Сумма должна быть 0 или больше, до 2 знаков"
                    : "Сумма должна быть больше 0, до 2 знаков");
        }
        return scale(value);
    }

    private static BigDecimal scale(BigDecimal value) {
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
