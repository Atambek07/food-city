package kg.foodcity.core.booking.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import kg.foodcity.core.booking.Reservation;
import kg.foodcity.core.booking.ReservationStatus;

/**
 * Бронь в ответе (схема {@code Reservation}). Время — в зоне Asia/Bishkek. Для гостевой ссылки {@code /b/{token}}
 * телефон маскируется {@code +996 *** ** 42} (decisions «Публичные токены»): ссылку пересылают.
 */
public record ReservationResponse(
        Long id,
        String publicToken,
        Long hallId,
        Long tableId,
        Long zoneId,
        OffsetDateTime startsAt,
        OffsetDateTime endsAt,
        int guests,
        String occasion,
        String name,
        String phone,
        String comment,
        ReservationStatus status,
        String cancelReason,
        Long preorderOrderId,
        String preorderToken,
        Deposit deposit,
        OffsetDateTime createdAt,
        long version) {

    /** Депозит: сумма, платёж order-service ({@code /pay/{paymentId}}) и где он сейчас. */
    public record Deposit(@JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount, Long paymentId,
            DepositStatus status) {
    }

    /** UNPAID — ждём оплату, PAID — у заведения, REFUNDED — возвращён гостю. */
    public enum DepositStatus {
        UNPAID, PAID, REFUNDED
    }

    public static ReservationResponse forGuest(Reservation r, ZoneId zone) {
        return from(r, zone, maskPhone(r.getPhone()));
    }

    public static ReservationResponse forStaff(Reservation r, ZoneId zone) {
        return from(r, zone, r.getPhone());
    }

    /** {@code +996555123442} → {@code +996 *** ** 42}. */
    public static String maskPhone(String phone) {
        return "+996 *** ** " + phone.substring(phone.length() - 2);
    }

    private static ReservationResponse from(Reservation r, ZoneId zone, String phone) {
        return new ReservationResponse(r.getId(), r.getPublicToken(), r.getHallId(), r.getTableId(), r.getZoneId(),
                local(r.getStartsAt(), zone), local(r.getEndsAt(), zone), r.getGuests(), r.getOccasion(), r.getName(),
                phone, r.getComment(), r.getStatus(), r.getCancelReason(), r.getPreorderOrderId(),
                r.getPreorderOrderToken(), deposit(r), local(r.getCreatedAt(), zone), r.getVersion());
    }

    private static Deposit deposit(Reservation r) {
        if (r.getDepositAmount() == null) {
            return null;
        }
        DepositStatus status = r.getDepositRefundedAt() != null ? DepositStatus.REFUNDED
                : r.getDepositPaidAt() != null ? DepositStatus.PAID : DepositStatus.UNPAID;
        return new Deposit(r.getDepositAmount(), r.getDepositPaymentId(), status);
    }

    private static OffsetDateTime local(OffsetDateTime time, ZoneId zone) {
        return time == null ? null : time.atZoneSameInstant(zone).toOffsetDateTime();
    }
}
