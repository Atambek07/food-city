package kg.foodcity.core.booking;

import java.util.EnumSet;
import java.util.Set;

/**
 * Статусы брони и разрешённые переходы (ТЗ §10): {@code (AWAITING_DEPOSIT →) PENDING → CONFIRMED → SEATED →
 * COMPLETED}; из ожидающих → {@code CANCELLED}; {@code CONFIRMED → NO_SHOW}. Запрещённый переход → 409.
 */
public enum ReservationStatus {

    AWAITING_DEPOSIT, PENDING, CONFIRMED, SEATED, COMPLETED, CANCELLED, NO_SHOW;

    /** Держат стол или зону: тот же список, что в WHERE у EXCLUDE (V50, decisions №25). */
    public static final Set<ReservationStatus> ACTIVE = EnumSet.of(AWAITING_DEPOSIT, PENDING, CONFIRMED, SEATED);

    public boolean canMoveTo(ReservationStatus next) {
        return switch (this) {
            case AWAITING_DEPOSIT -> next == PENDING || next == CANCELLED;
            case PENDING -> next == CONFIRMED || next == CANCELLED;
            case CONFIRMED -> next == SEATED || next == CANCELLED || next == NO_SHOW;
            case SEATED -> next == COMPLETED;
            case COMPLETED, CANCELLED, NO_SHOW -> false;
        };
    }
}
