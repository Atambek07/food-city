package kg.foodcity.core.booking;

/**
 * Событие «бронь изменилась» для уведомления гостя после коммита (ReservationNotifier). {@code event} —
 * CONFIRMED, REMINDER или STATUS_CHANGED (NotifyRequest в order.yaml); {@code preorderCancelPending} — предзаказ
 * отменённой брони надо отменить в order.
 */
public record ReservationChanged(Long reservationId, String token, Long customerId, String event,
        ReservationStatus status, String lang, boolean preorderCancelPending) {

    static ReservationChanged of(Reservation r, String event) {
        return new ReservationChanged(r.getId(), r.getPublicToken(), r.getCustomerId(), event, r.getStatus(),
                r.getLang(), r.isPreorderCancelPending());
    }
}
