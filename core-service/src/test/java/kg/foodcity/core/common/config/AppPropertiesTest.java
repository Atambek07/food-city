package kg.foodcity.core.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** Параметры app.* проверяются при старте (ЛР 9, задание 4): неверный — сервис не стартует и называет параметр. */
class AppPropertiesTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AppProperties.class)
    static class Config {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class)
            .withPropertyValues(
                    "app.jwt-secret=test-only-jwt-secret-at-least-32-bytes-long",
                    "app.internal-key=test-only-internal-key",
                    "app.order-url=http://order.test",
                    "app.frontend-origin=http://localhost:5173",
                    "app.files-dir=files",
                    "app.seed.dir=seed",
                    "app.telegram-bot-username=",
                    "app.rate-limit.reservations-per-minute=10",
                    "app.rate-limit.logins-per-minute=20",
                    "app.rate-limit.registrations-per-minute=5",
                    "app.access-ttl=PT15M",
                    "app.refresh-ttl=P30D",
                    "app.bootstrap-admin.phone=",
                    "app.bootstrap-admin.password=");

    @Test
    void validValuesAreBound() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            AppProperties app = context.getBean(AppProperties.class);
            assertThat(app.accessTtl()).isEqualTo(Duration.ofMinutes(15));
            assertThat(app.rateLimit().loginsPerMinute()).isEqualTo(20);
            assertThat(app.seed().dir()).isEqualTo("seed");
        });
    }

    @Test
    void shortJwtSecretStopsStartupAndNamesTheParameter() {
        runner.withPropertyValues("app.jwt-secret=short").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("jwtSecret");
        });
    }

    @Test
    void missingOrderUrlStopsStartup() {
        runner.withPropertyValues("app.order-url=").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("orderUrl");
        });
    }

    @Test
    void zeroRateLimitIsRejected() {
        runner.withPropertyValues("app.rate-limit.logins-per-minute=0").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("loginsPerMinute");
        });
    }
}
