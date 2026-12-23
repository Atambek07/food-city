package kg.foodcity.core.booking;

/**
 * Событие «бронь изменилась» для уведомления гостя после коммита (ReservationNotifier). {@code event} —
 * CONFIRMED, REMINDER или STATUS_CHANGED (NotifyRequest в order.yaml); {@code preorderToCancel} — id предзаказа,
 * который надо отменить вместе с бронью, иначе null.
 */
public record ReservationChanged(Long reservationId, String token, Long customerId, String event, ReservationStatus status, String lang,
        Long preorderToCancel, String cancelReason) {

    static ReservationChanged of(Reservation r, String event) {
        Long preorder = r.getStatus() == ReservationStatus.CANCELLED ? r.getPreorderOrderId() : null;
        return new ReservationChanged(r.getId(), r.getPublicToken(), r.getCustomerId(), event, r.getStatus(), r.getLang(),
                preorder, r.getCancelReason());
    }
}
