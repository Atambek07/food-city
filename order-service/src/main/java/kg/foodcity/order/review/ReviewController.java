package kg.foodcity.order.review;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import kg.foodcity.order.common.error.ForbiddenException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Отзывы (ТЗ §6.10, решение AT-03 №19). Права — SecurityConfig: GET /api/reviews открыт, POST — CUSTOMER,
 * /api/manage/reviews — VENUE_MANAGER (точка из токена), /api/admin/** — ADMIN.
 */
@RestController
@Tag(name = "Отзывы", description = "Отзывы на подзаказ, ответ менеджера, скрытие админом")
public class ReviewController {

    public record ReviewRequest(@NotNull Long venueOrderId, @NotNull @Min(1) @Max(5) Integer stars,
            @Size(max = 1000) String text) {
    }

    public record ReplyRequest(@NotBlank @Size(max = 1000) String reply) {
    }

    public record HiddenRequest(@NotNull Boolean hidden) {
    }

    private final ReviewService service;

    public ReviewController(ReviewService service) {
        this.service = service;
    }

    @Operation(operationId = "listReviews", summary = "Отзывы точки, без скрытых, новые сверху")
    @GetMapping("/api/reviews")
    public List<ReviewResponse> list(@RequestParam long venueId) {
        return service.byVenue(venueId, false);
    }

    @Operation(operationId = "createReview", summary = "Оставить отзыв на подзаказ своего завершённого заказа")
    @PostMapping("/api/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewResponse create(@Valid @RequestBody ReviewRequest request, @AuthenticationPrincipal Jwt jwt) {
        return service.create(Long.parseLong(jwt.getSubject()), request.venueOrderId(), request.stars(), request.text());
    }

    @Operation(operationId = "manageListReviews", summary = "Отзывы своей точки (со скрытыми)")
    @GetMapping("/api/manage/reviews")
    public List<ReviewResponse> manageList(@AuthenticationPrincipal Jwt jwt) {
        return service.byVenue(venueOf(jwt), true);
    }

    @Operation(operationId = "replyReview", summary = "Ответ менеджера на отзыв своей точки")
    @PutMapping("/api/manage/reviews/{id}/reply")
    public ReviewResponse reply(@PathVariable long id, @Valid @RequestBody ReplyRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return service.reply(id, venueOf(jwt), request.reply());
    }

    @Operation(operationId = "adminListReviews", summary = "Отзывы точки со скрытыми (админ)")
    @GetMapping("/api/admin/reviews")
    public List<ReviewResponse> adminList(@RequestParam long venueId) {
        return service.byVenue(venueId, true);
    }

    @Operation(operationId = "adminHideReview", summary = "Скрыть или показать отзыв")
    @PatchMapping("/api/admin/reviews/{id}/hidden")
    public ReviewResponse hide(@PathVariable long id, @Valid @RequestBody HiddenRequest request) {
        return service.setHidden(id, request.hidden());
    }

    private static long venueOf(Jwt jwt) {
        Number venueId = jwt.getClaim("venueId");
        if (venueId == null) {
            throw new ForbiddenException("У пользователя нет своей точки");
        }
        return venueId.longValue();
    }
}
