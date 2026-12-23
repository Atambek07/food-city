package kg.foodcity.order.board;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.OrderNumberService;
import kg.foodcity.order.order.VenueOrder;
import kg.foodcity.order.order.VenueOrderRepository;
import kg.foodcity.order.order.VenueOrderStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Табло (ТЗ С10): подзаказы текущего рабочего дня — {@code NEW}/{@code COOKING} в «Готовится», {@code READY} в
 * «Готово». Доставка на табло не попадает: её забирает курьер, а не гость. Порядок — по номеру заказа.
 */
@Service
public class BoardService {

    private final VenueOrderRepository venueOrders;
    private final OrderNumberService numbers;
    private final Clock clock;

    public BoardService(VenueOrderRepository venueOrders, OrderNumberService numbers, Clock clock) {
        this.venueOrders = venueOrders;
        this.numbers = numbers;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Board board() {
        List<Board.Item> preparing = new ArrayList<>();
        List<Board.Item> ready = new ArrayList<>();
        for (VenueOrder v : venueOrders.findForBoard(numbers.businessDate(OffsetDateTime.now(clock)))) {
            Board.Item item = new Board.Item(numbers.format(v.getOrder().getNumber()), v.getVenueId(),
                    new LocalizedText(v.getVenueNameKg(), v.getVenueNameRu()));
            (v.getStatus() == VenueOrderStatus.READY ? ready : preparing).add(item);
        }
        return new Board(preparing, ready);
    }
}
