package kg.foodcity.order.common.config;

import static org.assertj.core.api.Assertions.assertThat;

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
                    "app.core-url=http://core.test",
                    "app.bank.hmac-secret=",
                    "app.push.public-key=",
                    "app.push.private-key=",
                    "app.push.subject=http://localhost:5173",
                    "app.telegram.token=",
                    "app.telegram.username=foodcity_test_bot",
                    "app.rate-limit.orders-per-minute=10");

    @Test
    void validValuesAreBound() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            AppProperties app = context.getBean(AppProperties.class);
            assertThat(app.coreUrl()).isEqualTo("http://core.test");
            assertThat(app.telegram().username()).isEqualTo("foodcity_test_bot");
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
    void coreUrlWithoutSchemeStopsStartup() {
        runner.withPropertyValues("app.core-url=core-service:8081").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("coreUrl");
        });
    }
}
