package kg.foodcity.order.common.ws;

/**
 * Можно ли подписаться на {@code /topic/payments/{id}} с этим токеном заказа. Реализует модуль оплаты; интерфейс
 * здесь, чтобы {@code common.ws} не зависел от пакета {@code payment}.
 */
public interface PaymentTopicAccess {

    boolean canSubscribe(long paymentId, String orderToken);
}
