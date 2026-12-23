package kg.foodcity.order.common.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Планировщик ({@code @Scheduled}): автоотмена неоплаченных онлайн-заказов, повтор callback банка. В тестах
 * выключен ({@code app.scheduling.enabled=false}): тесты вызывают эти методы сами и не ловят фоновые запуски.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
