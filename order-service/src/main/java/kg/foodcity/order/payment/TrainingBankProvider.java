package kg.foodcity.order.payment;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import kg.foodcity.order.bank.BankService;
import kg.foodcity.order.common.security.Hmac;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Онлайн-оплата учебным банком (ТЗ §6.7, ADR 0003). Платёж и возврат — вызов API банка (здесь банк в том же
 * процессе, поэтому это вызов метода, как через SDK); результат оплаты приходит только HTTP-callback'ом с HMAC.
 */
@Component
@Profile("training-bank")
class TrainingBankProvider implements PaymentProvider {

    private final BankService bank;
    private final Environment environment;
    private final byte[] secret;

    TrainingBankProvider(BankService bank, Environment environment, @Value("${app.bank.hmac-secret}") String secret) {
        this.bank = bank;
        this.environment = environment;
        this.secret = Hmac.requireKey(secret, "BANK_HMAC_SECRET");
    }

    @Override
    public Payment.Provider type() {
        return Payment.Provider.TRAINING_BANK;
    }

    @Override
    public String createPayment(Payment payment) {
        // адрес читается при каждом платеже: в тестах в нём порт, который известен только после старта сервера
        String callbackUrl = environment.getRequiredProperty("app.bank.callback-url");
        return bank.create(String.valueOf(payment.getId()), payment.getAmount(), callbackUrl);
    }

    @Override
    public boolean verifyCallback(byte[] body, String signature) {
        if (signature == null) {
            return false;
        }
        byte[] expected = Hmac.sha256Hex(secret, body).getBytes(StandardCharsets.US_ASCII);
        byte[] given = signature.strip().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
        // isEqual сравнивает за постоянное время: по времени ответа подпись не подобрать
        return MessageDigest.isEqual(expected, given);
    }

    @Override
    public void refund(Payment payment, BigDecimal amount) {
        bank.refund(payment.getProviderRef(), amount);
    }
}
