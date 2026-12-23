package kg.foodcity.order.payment;

import jakarta.validation.constraints.NotNull;

/** «Оплачено» на месте (схема {@code MarkPaidRequest}): наличные, карта или QR-терминал заведения (AT-00 №12). */
public record MarkPaidRequest(@NotNull(message = "Укажите способ оплаты") Payment.Method method) {
}
