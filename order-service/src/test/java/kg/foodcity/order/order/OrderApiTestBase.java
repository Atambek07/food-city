package kg.foodcity.order.order;

import java.util.UUID;

import kg.foodcity.order.notify.PushGateway;
import kg.foodcity.order.TestcontainersConfiguration;
import kg.foodcity.order.order.client.CoreClient;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.telegram.telegrambots.meta.generics.TelegramClient;

/**
 * Общая основа API-тестов заказов: настоящий PostgreSQL (Testcontainers), core подменён mock-клиентом
 * (core /internal/quote сделают в AT-04b). Один Spring-контекст на все наследники — контейнер БД один.
 */
// настоящий порт: учебный банк шлёт callback по HTTP, как внешний сервис
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
abstract class OrderApiTestBase {
    static org.springframework.security.oauth2.jwt.Jwt cashierJwt() {
        return org.springframework.security.oauth2.jwt.Jwt.withTokenValue("cashier").header("alg", "none")
                .subject("50").claim("role", "CASHIER").build();
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    CoreClient coreClient;

    // Telegram: бот без токена выключен, в тестах вместо Bot API — mock (один контекст на все наследники)
    @MockitoBean
    TelegramClient telegramClient;

    // Web Push: в тестах вместо отправки в браузерные сервисы — mock (шифрование проверяет WebPushGatewayTest)
    @MockitoBean
    PushGateway pushGateway;

    // БД общая для всех тестов: каждый начинает с пустых заказов и счётчика номеров
    @BeforeEach
    void cleanOrders() {
        jdbc.execute("TRUNCATE orders, order_counter, payment, bank_payment, tg_subscription, push_subscription, saved_address, table_visit, shift_break, staff_shift, cash_movement, cash_shift, audit_log RESTART IDENTITY CASCADE");
        // R1: официант оформляет заказ за столом только на смене — у тестовых официантов (7, 60) смена идёт
        jdbc.update("INSERT INTO staff_shift (user_id, role, hall_id, status, started_at) VALUES (7, 'WAITER', 1, 'ON_SHIFT', now()), (60, 'WAITER', 1, 'ON_SHIFT', now())");
        // R4b: наличные принимаются только в открытой кассе — у кассира 50 смена открыта (id 1); наличные официантов
        // идут в неё же как в единственную открытую кассу
        jdbc.update("INSERT INTO cash_shift (cashier_id, cashier_name, opened_at, opening_float) VALUES (50, 'Касса 1', now() - interval '1 hour', 0)");
        // сценарии v0.4 с заказом гостя за столом по QR; выключенный флаг (по умолчанию) проверяет GuestQrOrderingApiTest
        jdbc.update("UPDATE setting SET value = 'true' WHERE key = 'guest.qr_ordering.enabled'");
    }
}
