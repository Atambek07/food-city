package kg.foodcity.order.history;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import kg.foodcity.order.TestcontainersConfiguration;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.OrderStatus;
import kg.foodcity.order.order.OrderType;
import kg.foodcity.order.order.PaymentMethod;
import kg.foodcity.order.order.PaymentStatus;
import kg.foodcity.order.order.VenueOrder;
import kg.foodcity.order.order.VenueOrderStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/** Фильтры списка заказов на настоящей PostgreSQL (ЛР 5–6: Specification, срез @DataJpaTest без веб-слоя). */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
class OrderSpecsTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 10);

    @Autowired
    OrderRepository orders;

    @BeforeEach
    void seed() {
        save(1, DAY, OrderType.PICKUP, OrderStatus.ACTIVE, "+996700111222", 1L);
        save(2, DAY, OrderType.DELIVERY, OrderStatus.COMPLETED, "+996555000333", 2L);
        save(3, DAY.plusDays(1), OrderType.PICKUP, OrderStatus.CANCELLED, "+996700999222", 1L, 2L);
    }

    @Test
    void emptyFilterReturnsAllNewestFirst() {
        assertThat(numbers(filter(null, null, null, null, null, null, null))).containsExactly(3, 2, 1);
    }

    @Test
    void venueFilterUsesExistsSoTwoVenueOrderIsNotDuplicated() {
        assertThat(numbers(filter(1L, null, null, null, null, null, null))).containsExactly(3, 1);
        assertThat(numbers(filter(2L, null, null, null, null, null, null))).containsExactly(3, 2);
        assertThat(orders.count(OrderSpecs.of(filter(2L, null, null, null, null, null, null)))).isEqualTo(2);
    }

    @Test
    void filtersCombineWithAnd() {
        assertThat(numbers(filter(1L, null, OrderType.PICKUP, DAY, DAY, null, null))).containsExactly(1);
        assertThat(numbers(filter(null, OrderStatus.COMPLETED, null, null, null, null, null))).containsExactly(2);
        assertThat(numbers(filter(null, null, null, DAY.plusDays(1), null, null, null))).containsExactly(3);
        assertThat(numbers(filter(null, null, null, null, null, 2, null))).containsExactly(2);
    }

    @Test
    void phoneMatchesLastDigits() {
        assertThat(numbers(filter(null, null, null, null, null, null, "9222"))).containsExactly(3);
        assertThat(numbers(filter(null, null, null, null, null, null, "222"))).containsExactly(3, 1);
    }

    private List<Integer> numbers(OrderFilter filter) {
        return orders.findAll(OrderSpecs.of(filter), PageRequest.of(0, 10, Sort.by(Sort.Order.desc("createdAt"))))
                .map(Order::getNumber).getContent();
    }

    private static OrderFilter filter(Long venueId, OrderStatus status, OrderType type, LocalDate from, LocalDate to,
            Integer number, String phone) {
        return new OrderFilter(venueId, status, type, null, from, to, number, phone);
    }

    private void save(int number, LocalDate day, OrderType type, OrderStatus status, String phone, Long... venues) {
        Order order = new Order();
        order.setNumber(number);
        order.setBusinessDate(day);
        order.setPublicToken(UUID.randomUUID().toString().replace("-", ""));
        order.setCustomerName("Гость " + number);
        order.setPhone(phone);
        order.setType(type);
        order.setStatus(status);
        order.setPaymentMethod(PaymentMethod.CASH);
        order.setPaymentStatus(PaymentStatus.UNPAID);
        order.setMoney(BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.TEN);
        order.setLang(Lang.ru);
        OffsetDateTime at = day.atTime(12, number).atOffset(ZoneOffset.ofHours(6));
        order.setConsentAt(at);
        order.setCreatedAt(at);
        for (Long venue : venues) {
            order.addVenueOrder(new VenueOrder(venue, "Точка " + venue, "Точка " + venue, VenueOrderStatus.NEW, 10));
        }
        orders.saveAndFlush(order);
    }
}
