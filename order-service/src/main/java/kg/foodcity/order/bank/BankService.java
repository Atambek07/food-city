package kg.foodcity.order.bank;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.NotFoundException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Учебный банк (ТЗ §6.7, ADR 0003): ведёт себя как чужой сервис. Классы {@code payment} не вызывает — о
 * результате сообщает только HTTP-callback ({@link BankCallbackSender}). Включён профилем {@code training-bank}
 * (решение 2026-12-22: в compose по умолчанию).
 */
@Service
@Profile("training-bank")
@Transactional
public class BankService {

    /** Получатель на странице банка (ТЗ §6.7 «получатель Food City»). */
    static final String MERCHANT_NAME = "Food City";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final BankPaymentRepository repository;
    private final Clock clock;

    public BankService(BankPaymentRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** Ответ страницы банка (схема {@code BankPayment} в order.yaml). */
    public record BankPaymentResponse(String id, BigDecimal amount, String merchantName, BankPayment.Status status,
            OffsetDateTime createdAt) {

        static BankPaymentResponse from(BankPayment b) {
            return new BankPaymentResponse(b.getId(), b.getAmount(), MERCHANT_NAME, b.getStatus(), b.getCreatedAt());
        }
    }

    /** Магазин заводит платёж (как вызов API банка). Возвращает id в банке — его кодирует QR. */
    public String create(String merchantRef, BigDecimal amount, String callbackUrl) {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        repository.save(new BankPayment(id, merchantRef, amount, callbackUrl, OffsetDateTime.now(clock)));
        return id;
    }

    @Transactional(readOnly = true)
    public BankPaymentResponse get(String id) {
        return BankPaymentResponse.from(find(id));
    }

    /** «Оплатить»: {@code PENDING → PAID}. Callback отправляет контроллер после коммита. */
    public BankPaymentResponse confirm(String id) {
        return BankPaymentResponse.from(finish(id, BankPayment.Status.PAID));
    }

    /** «Отклонить»: {@code PENDING → FAILED}. */
    public BankPaymentResponse decline(String id) {
        return BankPaymentResponse.from(finish(id, BankPayment.Status.FAILED));
    }

    /** Возврат по оплаченному платежу, можно частями; вернули всё — {@code REFUNDED}. */
    public void refund(String id, BigDecimal amount) {
        BankPayment payment = repository.findByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Платёж в банке не найден"));
        if (payment.getStatus() != BankPayment.Status.PAID) {
            throw new ConflictException("Платёж в банке в статусе " + payment.getStatus() + ", вернуть нельзя");
        }
        if (amount.signum() <= 0 || amount.compareTo(payment.getAmount().subtract(payment.getRefundedAmount())) > 0) {
            throw new BadRequestException("Сумма возврата больше оплаченной");
        }
        payment.addRefund(amount);
        if (payment.getRefundedAmount().compareTo(payment.getAmount()) == 0) {
            payment.setStatus(BankPayment.Status.REFUNDED);
        }
    }

    @Transactional(readOnly = true)
    public BankPayment find(String id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("Платёж в банке не найден"));
    }

    public void markCallbackSent(String id) {
        repository.findById(id).ifPresent(b -> b.setCallbackSentAt(OffsetDateTime.now(clock)));
    }

    /** Неудачная попытка доставки callback; возвращает число попыток. */
    public int markCallbackFailed(String id) {
        return repository.findById(id).map(BankPayment::failCallback).orElse(0);
    }

    @Transactional(readOnly = true)
    public List<String> findUndeliveredIds(int maxAttempts) {
        return repository.findUndeliveredIds(maxAttempts);
    }

    private BankPayment finish(String id, BankPayment.Status result) {
        BankPayment payment = repository.findByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Платёж в банке не найден"));
        if (payment.getStatus() != BankPayment.Status.PENDING) {
            throw new ConflictException("Платёж уже обработан: " + payment.getStatus());
        }
        payment.setStatus(result);
        return payment;
    }
}
