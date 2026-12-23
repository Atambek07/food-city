package kg.foodcity.order.waiter.dto;

import java.math.BigDecimal;
import java.util.List;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.dto.StaffOrderResponse;

/**
 * Счёт по столу (схема {@code Bill}): неоплаченные заказы стола и разбивка по точкам — у заведения отдельный чек
 * на точку (ТЗ §3). {@code total} — сколько взять с гостя: итоги заказов без отменённых подзаказов.
 */
public record Bill(String tableNumber, List<StaffOrderResponse> orders, List<VenueAmount> byVenue, BigDecimal total) {

    public record VenueAmount(Long venueId, LocalizedText venueName, BigDecimal amount) {
    }
}
