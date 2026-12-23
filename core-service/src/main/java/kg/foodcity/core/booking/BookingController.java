package kg.foodcity.core.booking;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import kg.foodcity.core.booking.dto.AvailabilityResponse;
import kg.foodcity.core.booking.dto.ReservationRequest;
import kg.foodcity.core.booking.dto.ReservationResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Бронь для гостя и клиента: свободные места, заявка, страница брони по ссылке, отмена, «мои брони».
 * Доступ — правила {@code /api/booking/**}, {@code /api/reservations/**} (открыты) и {@code /api/me/**} (CUSTOMER).
 */
@RestController
@Validated
@Tag(name = "Бронь", description = "Бронирование столов и зон (гость, клиент)")
public class BookingController {

    private final AvailabilityService availabilityService;
    private final ReservationService reservationService;

    public BookingController(AvailabilityService availabilityService, ReservationService reservationService) {
        this.availabilityService = availabilityService;
        this.reservationService = reservationService;
    }

    @Operation(summary = "Свободные столы и зоны на дату, время и число гостей")
    @GetMapping("/api/booking/availability")
    public AvailabilityResponse availability(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam @DateTimeFormat(pattern = "HH:mm") LocalTime time,
            @RequestParam(required = false) @Min(value = 1, message = "Длительность — от 1 ч") Integer duration,
            @RequestParam @Min(value = 1, message = "Гостей — от 1") int guests) {
        return availabilityService.find(date, time, duration, guests);
    }

    /** С JWT клиента бронь привязывается к его аккаунту; персонал и гость без входа — без привязки. */
    @Operation(summary = "Создать бронь (409 — место заняли или лимит броней на телефон)")
    @PostMapping("/api/reservations")
    @ResponseStatus(HttpStatus.CREATED)
    public ReservationResponse create(@Valid @RequestBody ReservationRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        Long customerId = jwt != null && "CUSTOMER".equals(jwt.getClaimAsString("role"))
                ? Long.valueOf(jwt.getSubject()) : null;
        return reservationService.create(request, customerId);
    }

    @Operation(summary = "Бронь по секретной ссылке /b/{token} (телефон замаскирован)")
    @GetMapping("/api/reservations/{token}")
    public ReservationResponse get(@PathVariable String token) {
        return reservationService.getByToken(token);
    }

    /** Схема {@code TelegramLink}, как у заказа в order.yaml. */
    public record TelegramLink(String url) {
    }

    @Operation(summary = "Ссылка на Telegram-бота для уведомлений по брони (AT-03 №22)")
    @GetMapping("/api/reservations/{token}/telegram-link")
    public TelegramLink telegramLink(@PathVariable String token) {
        return new TelegramLink(reservationService.telegramLink(token));
    }

    @Operation(summary = "Гость отменяет бронь (депозит — по сроку возврата)")
    @PostMapping("/api/reservations/{token}/cancel")
    public ReservationResponse cancel(@PathVariable String token) {
        return reservationService.cancelByGuest(token);
    }

    @Operation(summary = "Мои брони (клиент), новые сверху")
    @GetMapping("/api/me/reservations")
    public List<ReservationResponse> mine(@AuthenticationPrincipal Jwt jwt) {
        return reservationService.findMine(Long.valueOf(jwt.getSubject()));
    }
}
