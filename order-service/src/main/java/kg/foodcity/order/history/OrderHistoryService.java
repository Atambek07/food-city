package kg.foodcity.order.history;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderNumberService;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.dto.StaffOrderResponse;
import kg.foodcity.order.payment.PaymentRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Список заказов админки с фильтрами (Specification) и страницами, свежие сверху. Запросов на страницу — постоянное
 * число, а не по одному на заказ: доставка — в том же select (EntityGraph), подзаказы и позиции — пачками
 * (default_batch_fetch_size), последние платежи — одним запросом.
 */
@Service
public class OrderHistoryService {

    static final int MAX_SIZE = 100;

    private final OrderRepository orders;
    private final PaymentRepository payments;
    private final OrderNumberService numbers;

    public OrderHistoryService(OrderRepository orders, PaymentRepository payments, OrderNumberService numbers) {
        this.orders = orders;
        this.payments = payments;
        this.numbers = numbers;
    }

    @Transactional(readOnly = true)
    public OrderPageResponse find(OrderFilter filter, int page, int size) {
        PageRequest request = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_SIZE),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        Page<Order> found = orders.findAll(OrderSpecs.of(filter), request);
        Map<Long, Long> paymentIds = new HashMap<>();
        if (found.hasContent()) {
            payments.findLastIdsByOrderIds(found.map(Order::getId).getContent())
                    .forEach(row -> paymentIds.put((Long) row[0], (Long) row[1]));
        }
        List<StaffOrderResponse> items = found.map(o ->
                StaffOrderResponse.from(o, numbers.format(o.getNumber()), paymentIds.get(o.getId()))).getContent();
        return new OrderPageResponse(items, found.getNumber(), found.getTotalPages(), found.getTotalElements());
    }
}
