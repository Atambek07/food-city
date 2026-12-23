package kg.foodcity.order.payment;

import java.math.BigDecimal;

/**
 * Способ оплаты (ТЗ §6.7, ADR 0003). Подключить настоящий банк (Mbank, FreedomPay) = написать ещё одну
 * реализацию; заказы, кухня и касса при этом не меняются.
 */
public interface PaymentProvider {

    Payment.Provider type();

    /** Заводит платёж у провайдера. Возвращает его id ({@code provider_ref}) или null, если внешнего платежа нет. */
    String createPayment(Payment payment);

    /** Подпись callback от провайдера верна. Сравнение — за постоянное время. */
    boolean verifyCallback(byte[] body, String signature);

    /** Возвращает {@code amount} по уже оплаченному платежу (целиком или часть). */
    void refund(Payment payment, BigDecimal amount);
}
