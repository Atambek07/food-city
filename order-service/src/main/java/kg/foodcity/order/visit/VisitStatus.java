package kg.foodcity.order.visit;

/**
 * Статусы обслуживания стола (ТЗ v1.0 §9.6): {@code OPEN → SERVING → BILL_REQUESTED → PAID → CLEANING → CLOSED};
 * дозаказ возвращает {@code BILL_REQUESTED → SERVING}; гости ушли без заказа — {@code OPEN → CLOSED}.
 */
public enum VisitStatus {
    OPEN, SERVING, BILL_REQUESTED, PAID, CLEANING, CLOSED;

    public boolean canMoveTo(VisitStatus target) {
        return switch (this) {
            case OPEN -> target == SERVING || target == CLOSED || target == PAID;
            case SERVING -> target == BILL_REQUESTED || target == PAID;
            case BILL_REQUESTED -> target == SERVING || target == PAID;
            case PAID -> target == SERVING || target == CLEANING;
            case CLEANING -> target == CLOSED;
            case CLOSED -> false;
        };
    }

    public boolean active() {
        return this != CLOSED;
    }
}
