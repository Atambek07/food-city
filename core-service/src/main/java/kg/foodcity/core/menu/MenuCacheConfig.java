package kg.foodcity.core.menu;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Configuration;

/**
 * Включает Spring Cache. Отдельный сервер кэша не нужен: Spring Boot сам создаёт простой кэш в памяти
 * ({@code ConcurrentMapCacheManager}). Его достаточно: core-service запущен в одном экземпляре.
 */
@Configuration(proxyBeanMethods = false)
@EnableCaching
class MenuCacheConfig {
}
