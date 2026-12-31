package kg.foodcity.core;

import java.time.Duration;
import kg.foodcity.core.common.config.AppProperties;

/** AppProperties для тестов без контекста Spring — те же значения, что в test/resources/application.properties. */
public final class TestAppProperties {

    private TestAppProperties() {
    }

    public static AppProperties defaults() {
        return with("http://order.test", "seed");
    }

    public static AppProperties withOrderUrl(String orderUrl) {
        return with(orderUrl, "seed");
    }

    public static AppProperties withSeedDir(String seedDir) {
        return with("http://order.test", seedDir);
    }

    private static AppProperties with(String orderUrl, String seedDir) {
        return new AppProperties("test-only-jwt-secret-at-least-32-bytes-long", "test-only-internal-key", orderUrl,
                "http://localhost:5173", System.getProperty("java.io.tmpdir") + "/foodcity-core-test-files",
                new AppProperties.Seed(seedDir), "foodcity_test_bot",
                new AppProperties.RateLimit(100_000, 100_000, 100_000), Duration.ofMinutes(15), Duration.ofDays(30),
                new AppProperties.BootstrapAdmin("", ""));
    }
}
