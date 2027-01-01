package kg.foodcity.order.common.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Все параметры {@code app.*} order-service в одном месте, с проверкой при старте (ЛР 9, задание 4). Компоненты берут
 * их отсюда, а не через {@code @Value}. Не задана обязательная переменная — сервис не стартует и называет параметр.
 * <p>
 * Остаются строками: интервалы {@code @Scheduled}, условия {@code @Conditional*} (читаются до создания бинов) и
 * {@code app.bank.callback-url} — в тестах в нём порт, известный только после старта сервера (TrainingBankProvider).
 */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        /** Секрет подписи JWT (HS256), общий с core. */
        @NotBlank @Size(min = 32) String jwtSecret,
        /** Ключ межсервисных вызовов {@code /internal/**} (заголовок X-Internal-Key). */
        @NotBlank @Size(min = 16) String internalKey,
        /** Адрес core-service. */
        @NotBlank @Pattern(regexp = "https?://.+") String coreUrl,
        @Valid @NotNull Bank bank,
        @Valid @NotNull Push push,
        @Valid @NotNull Telegram telegram,
        @Valid @NotNull RateLimit rateLimit) {

    /** Учебный банк: ключ подписи callback (длину проверяет Hmac.requireKey там, где банк включён). */
    public record Bank(String hmacSecret) {
    }

    /** Web Push: VAPID-ключи base64url; пусто — выключен. subject — адрес сайта. */
    public record Push(String publicKey, String privateKey, String subject) {
    }

    /** Анонимных заказов с одного IP в минуту → больше — 429 (OrderRateLimitFilter). */
    public record RateLimit(@Positive int ordersPerMinute) {
    }

    /** Telegram-бот: без токена выключен; username — имя бота без @ для ссылки t.me. */
    /** {@code siteUrl} — адрес сайта для кнопки «Открыть заказ» (только https: Telegram не принимает localhost). */
    public record Telegram(String token, String username, String siteUrl) {
    }
}
