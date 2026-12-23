package kg.foodcity.order.payment;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Платёж для страницы {@code /pay/{id}} и для core (схема {@code Payment} в order.yaml). */
public record PaymentResponse(Long id, Payment.Provider provider, BigDecimal amount, Payment.Status status,
        String bankPaymentId, OffsetDateTime createdAt) {

    static PaymentResponse from(Payment p) {
        String bankId = p.getProvider() == Payment.Provider.TRAINING_BANK ? p.getProviderRef() : null;
        return new PaymentResponse(p.getId(), p.getProvider(), p.getAmount(), p.getStatus(), bankId, p.getCreatedAt());
    }
}
