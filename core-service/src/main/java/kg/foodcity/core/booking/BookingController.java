package kg.foodcity.core.booking;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.time.LocalTime;
import kg.foodcity.core.booking.dto.AvailabilityResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Бронь для гостя и клиента: свободные места, заявка, страница брони по ссылке, отмена, «мои брони». */
@RestController
@Validated
@Tag(name = "Бронь", description = "Бронирование столов и зон (гость, клиент)")
public class BookingController {

    private final AvailabilityService availabilityService;

    public BookingController(AvailabilityService availabilityService) {
        this.availabilityService = availabilityService;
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
}
