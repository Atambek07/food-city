package kg.foodcity.core.venue;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.math.RoundingMode;
import kg.foodcity.core.common.error.NotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Рейтинг точки от order-service после отзыва или скрытия (ТЗ §6.10, AT-14b-reviews). {@code /internal/**} —
 * только с {@code X-Internal-Key} (InternalKeyFilter). Order присылает уже посчитанное значение.
 */
@RestController
@Tag(name = "internal", description = "Вызовы order-service")
public class InternalVenueController {

    public record VenueRatingRequest(@NotNull @DecimalMin("0") @DecimalMax("5") BigDecimal ratingAvg,
            @NotNull @Min(0) Integer ratingCount) {
    }

    private final VenueRepository venues;

    public InternalVenueController(VenueRepository venues) {
        this.venues = venues;
    }

    @Operation(operationId = "internalSetVenueRating", summary = "Рейтинг точки после отзыва (order → core)")
    @PutMapping("/internal/venues/{id}/rating")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void setRating(@PathVariable Long id, @Valid @RequestBody VenueRatingRequest request) {
        Venue venue = venues.findById(id).orElseThrow(() -> new NotFoundException("Точка не найдена"));
        venue.setRating(request.ratingAvg().setScale(2, RoundingMode.HALF_UP), request.ratingCount());
    }
}
