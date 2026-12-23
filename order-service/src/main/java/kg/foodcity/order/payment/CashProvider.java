package kg.foodcity.order.payment;

import java.math.BigDecimal;
import org.springframework.stereotype.Component;

/**
 * Оплата на кассе или у стола: деньги принимает и возвращает человек, внешней системы нет. Платёж отмечает
 * официант или кассир (AT-07), callback не бывает — любая «подпись» отклоняется.
 */
@Component
class CashProvider implements PaymentProvider {

    @Override
    public Payment.Provider type() {
        return Payment.Provider.CASH;
    }

    @Override
    public String createPayment(Payment payment) {
        return null;
    }

    @Override
    public boolean verifyCallback(byte[] body, String signature) {
        return false;
    }

    /** Наличные возвращает кассир из кассы: внешнего вызова нет, сумму и статус записывает PaymentService. */
    @Override
    public void refund(Payment payment, BigDecimal amount) {
        // намеренно пусто: возвращать деньги некуда, кроме кассы
    }
}
