package kg.foodcity.order.order;

import java.util.EnumSet;
import java.util.Set;

/**
 * Статус подзаказа и разрешённые переходы (ТЗ §10):
 * <pre>
 * AWAITING_PAYMENT ─оплачен─▶ NEW ─принять(eta)─▶ COOKING ─▶ READY ─▶ HANDED_OVER
 * AWAITING_PAYMENT ─оплачен─▶ SCHEDULED                 (оплаченный предзаказ ждёт своего времени)
 * SCHEDULED ─время─▶ NEW
 * любой до HANDED_OVER ─▶ CANCELLED                     (гость — только до COOKING, это проверяет сервис)
 * </pre>
 * Переход не из списка — 409 (см. {@link OrderStatusService}).
 */
public enum VenueOrderStatus {
    AWAITING_PAYMENT, SCHEDULED, NEW, COOKING, READY, HANDED_OVER, CANCELLED;

    /** Кухня ещё не приняла: гость может отменить заказ (ТЗ §3). */
    public static final Set<VenueOrderStatus> GUEST_CANCELLABLE = EnumSet.of(AWAITING_PAYMENT, SCHEDULED, NEW);

    public boolean canMoveTo(VenueOrderStatus target) {
        return switch (this) {
            case AWAITING_PAYMENT -> target == NEW || target == SCHEDULED || target == CANCELLED;
            case SCHEDULED -> target == NEW || target == CANCELLED;
            case NEW -> target == COOKING || target == CANCELLED;
            case COOKING -> target == READY || target == CANCELLED;
            case READY -> target == HANDED_OVER || target == CANCELLED;
            case HANDED_OVER, CANCELLED -> false;
        };
    }
}
