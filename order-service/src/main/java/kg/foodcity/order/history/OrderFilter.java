package kg.foodcity.order.history;

import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import kg.foodcity.order.order.OrderSource;
import kg.foodcity.order.order.OrderStatus;
import kg.foodcity.order.order.OrderType;
import org.springframework.format.annotation.DateTimeFormat;

/** Фильтры списка заказов; все необязательны. {@code phone} — последние цифры, {@code number} — номер дня. */
public record OrderFilter(Long venueId, OrderStatus status, OrderType type, OrderSource source,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        Integer number,
        @Pattern(regexp = "\\d{4,12}", message = "Телефон: от 4 до 12 последних цифр") String phone) {
}
