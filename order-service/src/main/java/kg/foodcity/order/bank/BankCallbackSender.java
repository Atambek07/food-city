package kg.foodcity.order.bank;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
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
import org.springframework.web.client.RestClientException;

/**
 * Банк сообщает магазину результат: {@code POST callback_url}, тело JSON, заголовок {@code X-Bank-Signature} —
 * HMAC-SHA256 (hex) сырого тела ключом {@code BANK_HMAC_SECRET} (решения AT-00 №16 и 2026-12-22). В теле
 * {@code timestamp}: магазин отклоняет callback старше 5 минут, повтор старого запроса не пройдёт.
 * <p>
 * Магазин не ответил (сеть, 5xx) — банк повторяет раз в минуту, как настоящие банки; 4xx — магазин отказал
 * окончательно, повтор не поможет.
 */
@Component
@Profile("training-bank")
public class BankCallbackSender {

    public static final String SIGNATURE_HEADER = "X-Bank-Signature";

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

    /** Отправляет результат платежа. {@code true} — магазин принял или окончательно отказал. */
    public boolean deliver(String bankPaymentId) {
        BankPayment payment = bankService.find(bankPaymentId);
        byte[] body = toJson(payment);
        try {
            http.post().uri(payment.getCallbackUrl())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(SIGNATURE_HEADER, Hmac.sha256Hex(secret, body))
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException e) {
            log.error("Магазин отклонил callback платежа {}: {}", bankPaymentId, e.getStatusCode());
        } catch (RestClientException e) {
            log.warn("Callback платежа {} не доставлен, повторим: {}", bankPaymentId, e.getMessage());
            return false;
        }
        bankService.markCallbackSent(bankPaymentId);
        return true;
    }

    @Scheduled(fixedDelayString = "${app.bank.callback-retry-delay:PT1M}")
    void retryUndelivered() {
        bankService.findUndeliveredIds().forEach(this::deliver);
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
