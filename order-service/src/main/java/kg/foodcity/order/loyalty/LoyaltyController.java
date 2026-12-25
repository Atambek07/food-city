package kg.foodcity.order.loyalty;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Баланс и история баллов клиента (ТЗ §6.9). /api/me/** — только CUSTOMER (SecurityConfig). */
@RestController
@Tag(name = "Баллы", description = "Баланс и история баллов лояльности клиента")
public class LoyaltyController {

    private final LoyaltyService loyalty;

    public LoyaltyController(LoyaltyService loyalty) {
        this.loyalty = loyalty;
    }

    @Operation(operationId = "getMyLoyalty", summary = "Баланс и последние 50 операций")
    @GetMapping("/api/me/loyalty")
    public LoyaltyService.Account account(@AuthenticationPrincipal Jwt jwt) {
        return loyalty.account(Long.parseLong(jwt.getSubject()));
    }
}
