package kg.foodcity.order.board;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.OrderNumberService;
import kg.foodcity.order.order.VenueOrder;
import kg.foodcity.order.order.VenueOrderRepository;
import kg.foodcity.order.order.VenueOrderStatus;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Табло (ТЗ С10): подзаказы текущего рабочего дня — {@code NEW}/{@code COOKING} в «Готовится», {@code READY} в
 * «Готово». Доставка на табло не попадает: её забирает курьер, а не гость. Порядок — по номеру заказа.
 * <p>
 * {@code GET /api/board} опрашивают все ТВ и телефоны в зале — ответ кэшируется на 2 с; после любого изменения
 * подзаказа {@link BoardPublisher} пересчитывает табло ({@link #refresh}) и кэш сразу свежий.
 */
@Service
public class BoardService {

    private static final long CACHE_NANOS = TimeUnit.SECONDS.toNanos(2);

    /** Снимок и момент начала его чтения: более старое чтение не затирает более новое. */
    private record Cached(Board board, long readAt) {
    }

    private final AtomicReference<Cached> cache = new AtomicReference<>();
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
        Cached cached = cache.get();
        if (cached != null && System.nanoTime() - cached.readAt() < CACHE_NANOS) {
            return cached.board();
        }
        return load();
    }

    /** Свежее табло в отдельной транзакции: вызывается после коммита, когда старая транзакция уже закончилась. */
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public Board refresh() {
        return load();
    }

    private Board load() {
        long readAt = System.nanoTime();
        List<Board.Item> preparing = new ArrayList<>();
        List<Board.Item> ready = new ArrayList<>();
        for (VenueOrder v : venueOrders.findForBoard(numbers.businessDate(OffsetDateTime.now(clock)))) {
            Board.Item item = new Board.Item(numbers.format(v.getOrder().getNumber()), v.getVenueId(),
                    new LocalizedText(v.getVenueNameKg(), v.getVenueNameRu()));
            (v.getStatus() == VenueOrderStatus.READY ? ready : preparing).add(item);
        }
        Board board = new Board(preparing, ready);
        Cached fresh = new Cached(board, readAt);
        cache.accumulateAndGet(fresh, (old, now) -> old == null || now.readAt() - old.readAt() > 0 ? now : old);
        return board;
    }
}
