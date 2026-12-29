package kg.foodcity.core.booking.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import kg.foodcity.core.booking.Reservation;
import kg.foodcity.core.booking.ReservationStatus;
import kg.foodcity.core.common.i18n.LocalizedText;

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
        String tableNumber,
        LocalizedText zoneName,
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

    /** Где сидят: номер стола (как на табличке) или название зоны — чтобы кассир не искал по id. */
    public record Place(String tableNumber, LocalizedText zoneName) {
    }

    /** Депозит: сумма, платёж order-service ({@code /pay/{paymentId}}) и где он сейчас. */
    public record Deposit(@JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount, Long paymentId,
            DepositStatus status) {
    }

    /**
     * UNPAID — не оплачен, PAID — у заведения, REFUND_PENDING — возврат в пути (order ещё не подтвердил),
     * REFUND_FAILED — order отказал или не ответил за все попытки: нужна ручная проверка, REFUNDED — возвращён.
     */
    public enum DepositStatus {
        UNPAID, PAID, REFUND_PENDING, REFUND_FAILED, REFUNDED
    }

    public static ReservationResponse forGuest(Reservation r, Place place, ZoneId zone) {
        return from(r, place, zone, maskPhone(r.getPhone()));
    }

    public static ReservationResponse forStaff(Reservation r, Place place, ZoneId zone) {
        return from(r, place, zone, r.getPhone());
    }

    /** {@code +996555123442} → {@code +996 *** ** 42}. */
    public static String maskPhone(String phone) {
        return "+996 *** ** " + phone.substring(phone.length() - 2);
    }

    private static ReservationResponse from(Reservation r, Place place, ZoneId zone, String phone) {
        return new ReservationResponse(r.getId(), r.getPublicToken(), r.getHallId(), r.getTableId(), r.getZoneId(),
                place.tableNumber(), place.zoneName(),
                local(r.getStartsAt(), zone), local(r.getEndsAt(), zone), r.getGuests(), r.getOccasion(), r.getName(),
                phone, r.getComment(), r.getStatus(), r.getCancelReason(), r.getPreorderOrderId(),
                r.getPreorderOrderToken(), deposit(r), local(r.getCreatedAt(), zone), r.getVersion());
    }

    private static Deposit deposit(Reservation r) {
        if (r.getDepositAmount() == null) {
            return null;
        }
        DepositStatus status;
        if (r.getDepositRefundedAt() != null) {
            status = DepositStatus.REFUNDED;
        } else if (r.getDepositPaidAt() == null) {
            status = DepositStatus.UNPAID;
        } else if (r.getDepositAction() == Reservation.DepositAction.REFUND) {
            status = r.getDepositActionFailedAt() != null ? DepositStatus.REFUND_FAILED : DepositStatus.REFUND_PENDING;
        } else {
            status = DepositStatus.PAID;
        }
        return new Deposit(r.getDepositAmount(), r.getDepositPaymentId(), status);
    }

    private static OffsetDateTime local(OffsetDateTime time, ZoneId zone) {
        return time == null ? null : time.atZoneSameInstant(zone).toOffsetDateTime();
    }
}
