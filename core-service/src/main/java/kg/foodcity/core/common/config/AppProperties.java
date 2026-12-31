package kg.foodcity.core.common.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Все параметры {@code app.*} core-service в одном месте, с проверкой при старте (ЛР 9, задание 4). Компоненты берут
 * их отсюда, а не через {@code @Value}. Значения — в application.yml, секреты — из переменных окружения.
 * <p>
 * Не задана обязательная переменная — сервис не стартует: Spring пишет, какой параметр пустой или неверный
 * (например, {@code app.jwtSecret: size must be between 32 and ...}). Исключения: интервалы в {@code @Scheduled} и условия
 * {@code @ConditionalOnProperty} читаются до создания бинов, поэтому остаются строками-плейсхолдерами.
 */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        /** Секрет подписи JWT (HS256), общий с order. */
        @NotBlank @Size(min = 32) String jwtSecret,
        /** Ключ межсервисных вызовов {@code /internal/**} (заголовок X-Internal-Key). */
        @NotBlank @Size(min = 16) String internalKey,
        /** Адрес order-service. */
        @NotBlank @Pattern(regexp = "https?://.+") String orderUrl,
        /** Адрес сайта для гостя: QR столов ведут на него. */
        @NotBlank @Pattern(regexp = "https?://.+") String frontendOrigin,
        /** Папка фото блюд. */
        @NotBlank String filesDir,
        @Valid @NotNull Seed seed,
        /** Имя Telegram-бота для ссылок; пусто — ссылка на бота не выдаётся (503). */
        String telegramBotUsername,
        @Valid @NotNull RateLimit rateLimit,
        @NotNull Duration accessTtl,
        @NotNull Duration refreshTtl,
        /** Первый админ; пусто — не создаётся. */
        @Valid @NotNull BootstrapAdmin bootstrapAdmin) {

    /** Папка демо-данных меню (профиль demo-seed). */
    public record Seed(@NotBlank String dir) {
    }

    /** Запросов с одного IP в минуту, больше — 429. */
    public record RateLimit(@Positive int reservationsPerMinute, @Positive int loginsPerMinute,
            @Positive int registrationsPerMinute) {
    }

    public record BootstrapAdmin(String phone, String password) {
    }
}
