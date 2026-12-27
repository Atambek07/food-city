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
        jdbc.execute("TRUNCATE loyalty_tx, loyalty_account, orders, order_counter, payment, bank_payment, tg_subscription, push_subscription, saved_address RESTART IDENTITY CASCADE");
        // сценарии v0.4 с заказом гостя за столом по QR; выключенный флаг (по умолчанию) проверяет GuestQrOrderingApiTest
        jdbc.update("UPDATE setting SET value = 'true' WHERE key = 'guest.qr_ordering.enabled'");
    }
}
