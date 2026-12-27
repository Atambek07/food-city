package kg.foodcity.order.cashier;

import jakarta.validation.Valid;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.dto.ExternalOrderRequest;
import kg.foodcity.order.order.dto.StaffOrderResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ExternalOrderController {
    private final CashierService cashierService;

    public ExternalOrderController(CashierService cashierService) {
        this.cashierService = cashierService;
    }

    @PostMapping("/api/cashier/external-orders")
    @ResponseStatus(HttpStatus.CREATED)
    public StaffOrderResponse create(@Valid @RequestBody ExternalOrderRequest request,
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String language,
            @AuthenticationPrincipal Jwt cashier) {
        return cashierService.createExternal(request, Lang.fromHeader(language), cashier);
    }
}
