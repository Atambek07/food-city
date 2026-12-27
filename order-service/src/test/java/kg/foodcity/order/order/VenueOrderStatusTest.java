package kg.foodcity.order.order;

import static kg.foodcity.order.order.VenueOrderStatus.AWAITING_PAYMENT;
import static kg.foodcity.order.order.VenueOrderStatus.CANCELLED;
import static kg.foodcity.order.order.VenueOrderStatus.COOKING;
import static kg.foodcity.order.order.VenueOrderStatus.HELD;
import static kg.foodcity.order.order.VenueOrderStatus.HANDED_OVER;
import static kg.foodcity.order.order.VenueOrderStatus.NEW;
import static kg.foodcity.order.order.VenueOrderStatus.READY;
import static kg.foodcity.order.order.VenueOrderStatus.SCHEDULED;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Полная таблица переходов подзаказа ТЗ §10: всё, что не разрешено, — запрещено. */
class VenueOrderStatusTest {

    private static final Map<VenueOrderStatus, Set<VenueOrderStatus>> ALLOWED = Map.of(
            AWAITING_PAYMENT, EnumSet.of(NEW, SCHEDULED, CANCELLED),
            SCHEDULED, EnumSet.of(NEW, CANCELLED),
            HELD, EnumSet.of(NEW, CANCELLED),
            NEW, EnumSet.of(COOKING, CANCELLED),
            COOKING, EnumSet.of(READY, CANCELLED),
            READY, EnumSet.of(HANDED_OVER, CANCELLED),
            HANDED_OVER, EnumSet.noneOf(VenueOrderStatus.class),
            CANCELLED, EnumSet.noneOf(VenueOrderStatus.class));

    @Test
    void everyPairMatchesTheTable() {
        for (VenueOrderStatus from : VenueOrderStatus.values()) {
            for (VenueOrderStatus to : VenueOrderStatus.values()) {
                assertThat(from.canMoveTo(to)).as(from + " → " + to).isEqualTo(ALLOWED.get(from).contains(to));
            }
        }
    }

    @Test
    void guestCanCancelOnlyBeforeKitchenAccepted() {
        assertThat(VenueOrderStatus.GUEST_CANCELLABLE).containsExactlyInAnyOrder(AWAITING_PAYMENT, SCHEDULED, HELD, NEW);
    }
}
