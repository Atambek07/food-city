package kg.foodcity.order.bank;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import kg.foodcity.order.bank.BankService.BankPaymentResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API страницы учебного банка {@code /bank/pay/{id}} (order.yaml, тег bank). Вход без JWT: знать случайный id
 * платежа (ссылка из QR) = иметь право его оплатить.
 */
@RestController
@Profile("training-bank")
@RequestMapping("/bank/api/payments/{id}")
@Tag(name = "bank", description = "Учебный банк (имитация внешнего банка)")
public class BankController {

    private final BankService bankService;
    private final BankCallbackSender callbackSender;

    public BankController(BankService bankService, BankCallbackSender callbackSender) {
        this.bankService = bankService;
        this.callbackSender = callbackSender;
    }

    @Operation(summary = "Данные платежа для страницы банка")
    @GetMapping
    public BankPaymentResponse get(@PathVariable String id) {
        return bankService.get(id);
    }

    @Operation(summary = "«Оплатить»: PENDING → PAID, банк шлёт callback с HMAC")
    @PostMapping("/confirm")
    public BankPaymentResponse confirm(@PathVariable String id) {
        BankPaymentResponse paid = bankService.confirm(id);
        // транзакция банка уже закоммичена: магазин увидит PAID, даже если ответит не сразу
        callbackSender.deliver(id);
        return paid;
    }

    @Operation(summary = "«Отклонить»: PENDING → FAILED, банк шлёт callback с HMAC")
    @PostMapping("/decline")
    public BankPaymentResponse decline(@PathVariable String id) {
        BankPaymentResponse failed = bankService.decline(id);
        callbackSender.deliver(id);
        return failed;
    }
}
