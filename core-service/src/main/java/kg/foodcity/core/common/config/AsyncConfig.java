package kg.foodcity.core.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/** {@code @Async}: уведомления о брони и отмена предзаказа в order не задерживают ответ (пул Spring Boot). */
@Configuration
@EnableAsync
public class AsyncConfig {
}
