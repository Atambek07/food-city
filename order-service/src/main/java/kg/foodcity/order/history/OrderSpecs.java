package kg.foodcity.order.history;

import jakarta.persistence.criteria.Subquery;
import java.time.LocalDate;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderSource;
import kg.foodcity.order.order.OrderStatus;
import kg.foodcity.order.order.OrderType;
import kg.foodcity.order.order.VenueOrder;
import org.springframework.data.jpa.domain.Specification;

/**
 * Условия поиска заказов для списка в админке (ЛР 5, Specification). Пустой фильтр не добавляет условия:
 * {@code Specification.allOf(...)} пропускает null.
 */
final class OrderSpecs {

    private OrderSpecs() {
    }

    static Specification<Order> of(OrderFilter f) {
        return Specification.allOf(venue(f.venueId()), status(f.status()), type(f.type()), source(f.source()),
                from(f.from()), to(f.to()), number(f.number()), phoneEndsWith(f.phone()));
    }

    /** Есть подзаказ этой точки: exists, а не join — иначе заказ из двух точек задвоился бы в странице. */
    static Specification<Order> venue(Long venueId) {
        return venueId == null ? null : (root, query, cb) -> {
            Subquery<Long> sub = query.subquery(Long.class);
            var vo = sub.from(VenueOrder.class);
            sub.select(vo.get("id")).where(cb.equal(vo.get("order"), root), cb.equal(vo.get("venueId"), venueId));
            return cb.exists(sub);
        };
    }

    static Specification<Order> status(OrderStatus status) {
        return status == null ? null : (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    static Specification<Order> type(OrderType type) {
        return type == null ? null : (root, query, cb) -> cb.equal(root.get("type"), type);
    }

    static Specification<Order> source(OrderSource source) {
        return source == null ? null : (root, query, cb) -> cb.equal(root.get("source"), source);
    }

    /** По рабочему дню заказа (businessDate), а не по UTC-времени создания: так же считает касса и отчёты. */
    static Specification<Order> from(LocalDate from) {
        return from == null ? null : (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("businessDate"), from);
    }

    static Specification<Order> to(LocalDate to) {
        return to == null ? null : (root, query, cb) -> cb.lessThanOrEqualTo(root.get("businessDate"), to);
    }

    static Specification<Order> number(Integer number) {
        return number == null ? null : (root, query, cb) -> cb.equal(root.get("number"), number);
    }

    /** Последние цифры телефона (как на кассе): в базе номер хранится цифрами с кодом страны. */
    static Specification<Order> phoneEndsWith(String digits) {
        return digits == null || digits.isBlank() ? null
                : (root, query, cb) -> cb.like(root.get("phone"), "%" + digits);
    }
}
