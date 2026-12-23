package kg.foodcity.order.bank;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Set;
import kg.foodcity.order.common.security.Hmac;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Банк сообщает магазину результат: {@code POST callback_url}, тело JSON, заголовок {@code X-Bank-Signature} —
 * HMAC-SHA256 (hex) сырого тела ключом {@code BANK_HMAC_SECRET} (решения AT-00 №16 и 2026-12-22). В теле
 * {@code timestamp}: магазин отклоняет callback старше 5 минут, повтор старого запроса не пройдёт.
 * <p>
 * Окончательный отказ магазина — только 400, 403, 404 (тело, подпись, платёж не те: повтор не поможет). Всё
 * остальное (409, 408, 423, 429, 5xx, сеть, любая ошибка) — банк повторяет раз в минуту, до
 * {@link #MAX_ATTEMPTS} попыток, затем ERROR в логе: деньги списаны, магазин о них не знает — нужен человек.
 */
@Component
@Profile("training-bank")
public class BankCallbackSender {

    public static final String SIGNATURE_HEADER = "X-Bank-Signature";

    /** 30 попыток раз в минуту ≈ полчаса — дольше автоотмены ⚠ payment.online.timeout по умолчанию. */
    static final int MAX_ATTEMPTS = 30;

    /** 400, 403, 404: тело, подпись или платёж не те — повтор того же запроса не поможет. */
    private static final Set<Integer> FINAL_REJECTIONS = Set.of(400, 403, 404);

    private static final Logger log = LoggerFactory.getLogger(BankCallbackSender.class);

    /** Тело callback (схема {@code BankCallback} в order.yaml). */
    record CallbackBody(String bankPaymentId, String merchantRef, BigDecimal amount, BankPayment.Status status,
            OffsetDateTime timestamp) {
    }

    private final BankService bankService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final byte[] secret;
    private final RestClient http;

    public BankCallbackSender(BankService bankService, ObjectMapper objectMapper, Clock clock,
            RestClient.Builder builder, @Value("${app.bank.hmac-secret}") String secret) {
        this.bankService = bankService;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.secret = Hmac.requireKey(secret, "BANK_HMAC_SECRET");
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.http = builder.clone().requestFactory(factory).build();
    }

    /**
     * Отправляет результат платежа. {@code true} — магазин принял или окончательно отказал. Не бросает исключений:
     * оплата в банке уже зафиксирована, гость не должен получить 500 из-за магазина.
     */
    public boolean deliver(String bankPaymentId) {
        try {
            BankPayment payment = bankService.find(bankPaymentId);
            byte[] body = toJson(payment);
            http.post().uri(payment.getCallbackUrl())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(SIGNATURE_HEADER, Hmac.sha256Hex(secret, body))
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException e) {
            if (!FINAL_REJECTIONS.contains(e.getStatusCode().value())) {
                return retryLater(bankPaymentId, e.getStatusCode().toString());
            }
            log.error("Магазин окончательно отклонил callback платежа {}: {}", bankPaymentId, e.getStatusCode());
        } catch (RuntimeException e) {
            return retryLater(bankPaymentId, e.toString());
        }
        bankService.markCallbackSent(bankPaymentId);
        return true;
    }

    @Scheduled(fixedDelayString = "${app.bank.callback-retry-delay:PT1M}")
    public void retryUndelivered() {
        bankService.findUndeliveredIds(MAX_ATTEMPTS).forEach(this::deliver);
    }

    private boolean retryLater(String bankPaymentId, String reason) {
        try {
            int attempts = bankService.markCallbackFailed(bankPaymentId);
            if (attempts >= MAX_ATTEMPTS) {
                log.error("Callback платежа {} не доставлен за {} попыток, повторов больше не будет: {}",
                        bankPaymentId, attempts, reason);
            } else {
                log.warn("Callback платежа {} не доставлен (попытка {}), повторим: {}", bankPaymentId, attempts, reason);
            }
        } catch (RuntimeException e) {
            log.error("Не удалось записать попытку callback платежа {}: {}", bankPaymentId, e.toString());
        }
        return false;
    }

    private byte[] toJson(BankPayment payment) {
        CallbackBody callback = new CallbackBody(payment.getId(), payment.getMerchantRef(), payment.getAmount(),
                payment.getStatus(), OffsetDateTime.now(clock));
        try {
            return objectMapper.writeValueAsBytes(callback);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось собрать callback", e);
        }
    }
}
