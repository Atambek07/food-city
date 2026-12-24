package kg.foodcity.core.booking.dto;

import jakarta.validation.constraints.NotNull;

/** Тело {@code POST /internal/reservations/{id}/deposit-paid} (order → core). */
public record DepositPaidRequest(@NotNull(message = "Укажите платёж") Long paymentId) {
}
