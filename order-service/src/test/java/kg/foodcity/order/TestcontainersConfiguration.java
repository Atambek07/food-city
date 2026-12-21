package kg.foodcity.order;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Настоящий PostgreSQL 16 в Docker для тестов: миграции Flyway и SQL проверяются на той же СУБД, что в проде.
 * {@code @ServiceConnection} сам подставляет url, логин и пароль контейнера в datasource.
 * Подключение: {@code @Import(TestcontainersConfiguration.class)} у теста.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgres() {
        return new PostgreSQLContainer<>("postgres:16-alpine");
    }
}
