package kg.foodcity.order.payment;

import jakarta.validation.constraints.NotNull;

/**
 * «Оплачено» на месте (схема {@code MarkPaidRequest}): наличные, карта или QR-терминал заведения (AT-00 №12).
 * {@code cashShiftId} — касса, куда официант отнёс наличные (нужна, если открыто несколько; у кассира — его смена).
 */
public record MarkPaidRequest(@NotNull(message = "Укажите способ оплаты") Payment.Method method, Long cashShiftId) {
}
