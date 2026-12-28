package kg.foodcity.order.guest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import kg.foodcity.order.guest.GuestVisitService.GuestRequestBody;
import kg.foodcity.order.guest.GuestVisitService.GuestVisit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "guest", description = "Гость за столом по QR: статус блюд, вызов официанта, счёт, пожелание (без входа)")
@RestController
public class GuestVisitController {

    private final GuestVisitService service;

    public GuestVisitController(GuestVisitService service) {
        this.service = service;
    }

    @Operation(summary = "Текущее посещение стола по QR (404 — стол ещё не открыт)")
    @GetMapping("/api/guest/tables/{qrToken}")
    public GuestVisit byTable(@PathVariable String qrToken) {
        return service.byTable(qrToken);
    }

    @Operation(summary = "Позвать официанта, попросить счёт или оставить пожелание")
    @PostMapping("/api/guest/visits/{token}/requests")
    public GuestVisit request(@PathVariable String token, @RequestBody GuestRequestBody body) {
        return service.request(token, body);
    }
}
