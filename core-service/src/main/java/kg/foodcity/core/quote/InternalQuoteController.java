package kg.foodcity.core.quote;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kg.foodcity.core.quote.dto.InternalQuoteRequest;
import kg.foodcity.core.quote.dto.InternalQuoteResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /internal/quote} — order → core (ТЗ §8, AT-04b). Доступ только с {@code X-Internal-Key}
 * (InternalKeyFilter), снаружи Caddy этот путь не отдаёт.
 */
@RestController
@Tag(name = "internal", description = "Вызовы order-service")
public class InternalQuoteController {

    private final QuoteService quoteService;

    public InternalQuoteController(QuoteService quoteService) {
        this.quoteService = quoteService;
    }

    @Operation(operationId = "internalQuote",
            summary = "Цены, модификаторы, стоп-лист, расписание, «временно закрыто», стол (order → core)")
    @PostMapping("/internal/quote")
    public InternalQuoteResponse quote(@Valid @RequestBody InternalQuoteRequest request) {
        return quoteService.quote(request);
    }
}
