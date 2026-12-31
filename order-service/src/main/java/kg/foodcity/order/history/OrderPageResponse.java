package kg.foodcity.order.history;

import java.util.List;
import kg.foodcity.order.order.dto.StaffOrderResponse;

/** Страница списка заказов: {@code page} с нуля. */
public record OrderPageResponse(List<StaffOrderResponse> items, int page, int totalPages, long totalElements) {
}
