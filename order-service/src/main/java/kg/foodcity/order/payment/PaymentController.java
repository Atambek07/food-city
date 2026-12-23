package kg.foodcity.order.payment;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.math.BigDecimal;
import kg.foodcity.order.common.error.PayloadTooLargeException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Оплата (order.yaml, теги payments и internal). Гость — по секретному токену заказа; callback — по подписи
 * HMAC; {@code /internal/**} — по {@code X-Internal-Key} (InternalKeyFilter). Логика — в {@link PaymentService}.
 */
@RestController
@Tag(name = "payments", description = "Онлайн-оплата, callback банка, депозит брони")
public class PaymentController {

    static final String SIGNATURE_HEADER = "X-Bank-Signature";

    static final int MAX_CALLBACK_BYTES = 8 * 1024;

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    /** Тело {@code POST /internal/payments} (схема {@code DepositPaymentRequest}). */
    public record DepositPaymentRequest(@NotNull @Positive Long reservationId,
            @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount,
            @NotBlank @Size(min = 32, max = 32) String reservationToken) {
    }

    @Operation(summary = "Платёж для страницы /pay/{id} (нужен ?token= заказа)")
    @GetMapping("/api/payments/{id}")
    public PaymentResponse get(@PathVariable Long id, @RequestParam(required = false) String token) {
        return paymentService.get(id, token);
    }

    @Operation(summary = "Новый платёж после отказа в банке (пока заказ ждёт оплаты)")
    @PostMapping("/api/orders/{token}/payment")
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentResponse retry(@PathVariable String token) {
        return paymentService.retry(token);
    }

    /**
     * Сырое тело: подпись считается от байтов, которые прислал банк, а не от пересобранного JSON. Читается не больше
     * {@link #MAX_CALLBACK_BYTES}: больше → 413 до расчёта HMAC (callback — ~200 байт, большое тело — мусор).
     */
    @Operation(summary = "Callback учебного банка (HMAC-SHA256 в X-Bank-Signature)")
    @PostMapping("/api/payments/callback")
    public void callback(HttpServletRequest request,
            @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature) throws IOException {
        if (request.getContentLengthLong() > MAX_CALLBACK_BYTES) {
            throw new PayloadTooLargeException(MAX_CALLBACK_BYTES);
        }
        byte[] body = request.getInputStream().readNBytes(MAX_CALLBACK_BYTES + 1);
        if (body.length > MAX_CALLBACK_BYTES) {
            throw new PayloadTooLargeException(MAX_CALLBACK_BYTES);
        }
        paymentService.handleCallback(body, signature);
    }

    @Operation(summary = "Платёж депозита брони (core → order): 201 — создан, 200 — повтор")
    @PostMapping("/internal/payments")
    public ResponseEntity<PaymentResponse> createDeposit(@Valid @RequestBody DepositPaymentRequest request) {
        PaymentService.DepositResult result = paymentService.createDeposit(request.reservationId(), request.amount(),
                request.reservationToken());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.payment());
    }

    @Operation(summary = "Возврат депозита брони (core → order)")
    @PostMapping("/internal/payments/{id}/refund")
    public PaymentResponse refundDeposit(@PathVariable Long id) {
        return paymentService.refundDeposit(id);
    }

    @Operation(summary = "Аннулировать неоплаченный депозит брони (core → order): PENDING → EXPIRED")
    @PostMapping("/internal/payments/{id}/cancel")
    public PaymentResponse cancelDeposit(@PathVariable Long id) {
        return paymentService.cancelDeposit(id);
    }
}
