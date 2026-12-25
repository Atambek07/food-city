package kg.foodcity.core.venue;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import kg.foodcity.core.venue.dto.ValidWeek;
import kg.foodcity.core.venue.dto.VenueHoursRequest;
import kg.foodcity.core.venue.dto.VenueHoursResponse;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Часы работы точки (контракт BK-08): полная замена недели. Менеджер — {@code /api/manage/...}, только своя точка
 * (проверяет сервис); админ — {@code /api/admin/...}, любая точка. Роли по префиксу пути проверяет SecurityConfig.
 * <p>
 * Тело — массив, поэтому проверку включает {@code @Validated} на классе (как в MenuController): так Bean Validation
 * проверяет каждый элемент ({@code List<@Valid ...>}) и весь массив ({@code @Size}, {@code @ValidWeek}), а ошибки
 * приходят как 400 {@code /problems/validation} с именами полей.
 */
@RestController
@Validated
@Tag(name = "Часы работы", description = "Расписание точки по дням недели")
public class VenueHoursController {

    private final VenueHoursService venueHoursService;

    public VenueHoursController(VenueHoursService venueHoursService) {
        this.venueHoursService = venueHoursService;
    }

    @Operation(operationId = "setVenueHours",
            summary = "Менеджер: часы работы своей точки (полная замена, 24/7 = 00:00–24:00)")
    @PutMapping("/api/manage/venues/{id}/hours")
    public List<VenueHoursResponse> setHours(@PathVariable Long id,
            @RequestBody @Size(max = 7, message = "В неделе не больше 7 дней") @ValidWeek
            List<@NotNull(message = "Укажите день") @Valid VenueHoursRequest> hours) {
        return venueHoursService.replaceOwn(id, hours);
    }

    @Operation(operationId = "setVenueHoursAdmin",
            summary = "Админка: часы работы любой точки (полная замена, 24/7 = 00:00–24:00)")
    @PutMapping("/api/admin/venues/{id}/hours")
    public List<VenueHoursResponse> setHoursAdmin(@PathVariable Long id,
            @RequestBody @Size(max = 7, message = "В неделе не больше 7 дней") @ValidWeek
            List<@NotNull(message = "Укажите день") @Valid VenueHoursRequest> hours) {
        return venueHoursService.replace(id, hours);
    }
}
