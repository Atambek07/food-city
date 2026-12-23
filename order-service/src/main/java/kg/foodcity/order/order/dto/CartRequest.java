package kg.foodcity.order.order.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.order.order.OrderType;

/**
 * Общая часть {@link QuoteRequest} и {@link CreateOrderRequest} (в order.yaml {@code CreateOrderRequest} —
 * это {@code allOf: QuoteRequest + поля гостя}). Расчёт корзины работает с любым из них.
 */
public interface CartRequest {

    OrderType type();

    String tableQrToken();

    Boolean serveToTable();

    OffsetDateTime scheduledAt();

    DeliveryAddress delivery();

    List<CartItem> items();

    String promoCode();

    BigDecimal pointsToUse();
}
