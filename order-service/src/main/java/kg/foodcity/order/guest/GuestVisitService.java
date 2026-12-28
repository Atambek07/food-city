package kg.foodcity.order.guest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderItem;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.OrderStatus;
import kg.foodcity.order.order.VenueOrder;
import kg.foodcity.order.order.VenueOrderStatus;
import kg.foodcity.order.order.client.CoreClient;
import kg.foodcity.order.staffrequest.StaffRequest;
import kg.foodcity.order.staffrequest.StaffRequestService;
import kg.foodcity.order.visit.TableVisit;
import kg.foodcity.order.visit.TableVisitRepository;
import kg.foodcity.order.visit.VisitService;
import kg.foodcity.order.visit.VisitService.VisitSummary;
import kg.foodcity.order.visit.VisitStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Гость за столом по QR (R7, ТЗ v1.0 §6.8): статус блюд своего визита, вызов официанта, счёт, пожелание. QR стола
 * постоянный, поэтому гость получает токен текущего визита: обращения идут только к нему, и после закрытия стола телефон
 * прошлых гостей ничего не видит и не может. Внутренние комментарии, официант и данные гостей не показываются.
 */
@Service
public class GuestVisitService {

    /** Этап блюда для гостя: курс ждёт команды, принят, готовится, готово (несут), подано. */
    public enum GuestItemStatus { WAITING, ACCEPTED, COOKING, READY, SERVED }

    public record GuestItem(Long id, LocalizedText name, int qty, BigDecimal lineTotal, GuestItemStatus status,
            OffsetDateTime etaAt, int course) {
    }

    public record GuestCall(Long id, StaffRequest.Type type, StaffRequest.Status status, OffsetDateTime createdAt,
            String text) {
    }

    public record GuestVisit(String token, String tableNumber, VisitStatus status, OffsetDateTime openedAt,
            List<GuestItem> items, BigDecimal total, BigDecimal amountDue, List<GuestCall> calls) {
    }

    public record GuestRequestBody(StaffRequest.Type type, String text) {
    }

    private final CoreClient core;
    private final TableVisitRepository visits;
    private final OrderRepository orders;
    private final VisitService visitService;
    private final StaffRequestService requests;

    public GuestVisitService(CoreClient core, TableVisitRepository visits, OrderRepository orders,
            VisitService visitService, StaffRequestService requests) {
        this.core = core;
        this.visits = visits;
        this.orders = orders;
        this.visitService = visitService;
        this.requests = requests;
    }

    /** Текущий визит стола по QR; стол не обслуживается (или его убирают) — 404. */
    @Transactional(readOnly = true)
    public GuestVisit byTable(String qrToken) {
        CoreClient.TablePublic table = core.table(qrToken.strip());
        TableVisit visit = visits.findActive(table.hall().id(), table.number())
                .filter(v -> StaffRequestService.GUEST_VISIBLE.contains(v.getStatus()))
                .orElseThrow(() -> new NotFoundException("Стол ещё не открыт: официант подойдёт"));
        return view(visit);
    }

    @Transactional
    public GuestVisit request(String visitToken, GuestRequestBody body) {
        Long id = visits.findIdByPublicToken(visitToken).orElseThrow(() -> new NotFoundException("Посещение не найдено"));
        // блокировка строки визита до проверок: стол могли закрыть или оплатить между нажатием и запросом
        TableVisit visit = visits.findForUpdate(id).orElseThrow(() -> new NotFoundException("Посещение не найдено"));
        if (body != null && body.type() == StaffRequest.Type.GUEST_BILL && visitService.summaryOf(visit).ordersCount() == 0) {
            throw new ConflictException("Пока нечего оплачивать");
        }
        requests.guestRequest(visit.getId(), body == null ? null : body.type(), body == null ? null : body.text());
        return view(visit);
    }

    private GuestVisit view(TableVisit visit) {
        VisitSummary summary = visitService.summaryOf(visit);
        List<GuestItem> items = new ArrayList<>();
        for (Order order : orders.findByVisitIds(List.of(visit.getId()))) {
            if (order.getStatus() == OrderStatus.CANCELLED) {
                continue;
            }
            for (VenueOrder vo : order.getVenueOrders()) {
                if (vo.getStatus() == VenueOrderStatus.CANCELLED) {
                    continue;
                }
                OffsetDateTime eta = vo.getStatus() == VenueOrderStatus.COOKING && vo.getAcceptedAt() != null
                        && vo.getEtaMinutes() != null ? vo.getAcceptedAt().plusMinutes(vo.getEtaMinutes()) : null;
                for (OrderItem item : vo.getItems()) {
                    GuestItemStatus status = status(vo.getStatus(), item);
                    items.add(new GuestItem(item.getId(), new LocalizedText(item.getNameKg(), item.getNameRu()),
                            item.getQty(), item.getLineTotal(), status, status == GuestItemStatus.COOKING ? eta : null,
                            vo.getCourse()));
                }
            }
        }
        items.sort(Comparator.comparing(GuestItem::status).thenComparing(GuestItem::id));
        List<GuestCall> calls = requests.guestRequests(visit.getId()).stream().limit(10)
                .map(r -> new GuestCall(r.getId(), r.getType(), r.getStatus(), r.getCreatedAt(), r.getText())).toList();
        return new GuestVisit(visit.getPublicToken(), visit.getTableNumber(), visit.getStatus(), visit.getOpenedAt(),
                items, summary.total(), summary.amountDue(), calls);
    }

    private static GuestItemStatus status(VenueOrderStatus status, OrderItem item) {
        return switch (status) {
            case HELD -> GuestItemStatus.WAITING;
            case COOKING -> item.getReadyAt() != null ? GuestItemStatus.READY : GuestItemStatus.COOKING;
            case READY -> GuestItemStatus.READY;
            case HANDED_OVER -> GuestItemStatus.SERVED;
            default -> GuestItemStatus.ACCEPTED;
        };
    }
}
