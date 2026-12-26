package kg.foodcity.order.notify;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Заглушки VAPID из старого .env.example не должны валить запуск order-service. */
class PushEnabledTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PushConfig.class)
            .withPropertyValues("app.push.subject=https://foodcity.test");

    @Test
    void keyIsSetOnlyWhenReal() {
        assertThat(PushEnabled.isSet(null)).isFalse();
        assertThat(PushEnabled.isSet(" ")).isFalse();
        assertThat(PushEnabled.isSet("change-me")).isFalse();
        assertThat(PushEnabled.isSet(" change-me ")).isFalse();
        assertThat(PushEnabled.isSet("BAbc_def-123")).isTrue();
    }

    @Test
    void placeholderKeysStartWithoutGateway() {
        runner.withPropertyValues("app.push.public-key=change-me", "app.push.private-key=change-me")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).doesNotHaveBean(PushGateway.class);
                });
    }

    @Test
    void emptyKeysStartWithoutGateway() {
        runner.withPropertyValues("app.push.public-key=", "app.push.private-key=")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).doesNotHaveBean(PushGateway.class);
                });
    }
}
