package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import kg.foodcity.order.notify.PushTarget;
import kg.foodcity.order.order.dto.CartItem;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.OrderResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Web Push (ТЗ §12 [Э2], AT-14b-webpush): подписка браузера по заказу и брони, уведомления «готово», «в пути»,
 * «бронь подтверждена / напоминание». Отправку подменяет mock {@code PushGateway} (OrderApiTestBase); само
 * шифрование и VAPID — WebPushGatewayTest.
 */
class PushApiTest extends OrderApiTestBase {

    private static final String INTERNAL_KEY = "test-only-internal-key-at-least-32-chars";
    private static final String ENDPOINT = "https://fcm.googleapis.com/fcm/send/abc123";
    private static final String RESERVATION = "R".repeat(32);

    @Autowired
    OrderService orderService;

    @Autowired
    OrderStatusService statusService;

    @BeforeEach
    void coreAnswers() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), null));
    }

    @Test
    void publicKeyForBrowser() throws Exception {
        mvc.perform(get("/api/push/public-key"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicKey").value("BTestPublicKeyForPushOnly"));
    }

    @Test
    void subscribeOnceAndValidate() throws Exception {
        OrderResponse order = order();
        subscribe("orders", order.publicToken(), ENDPOINT).andExpect(status().isNoContent());
        subscribe("orders", order.publicToken(), ENDPOINT).andExpect(status().isNoContent());
        assertThat(count()).as("повтор той же подписки не дублирует").isEqualTo(1);

        subscribe("orders", "A".repeat(32), ENDPOINT).andExpect(status().isNotFound());
        subscribe("orders", order.publicToken(), "http://evil.test/push").andExpect(status().isBadRequest());
        // не push-сервис браузера: сервер не должен слать POST во внутреннюю сеть (SSRF)
        subscribe("orders", order.publicToken(), "https://169.254.169.254/latest").andExpect(status().isBadRequest());
        subscribe("orders", order.publicToken(), "https://core-service:8081/internal/x").andExpect(status().isBadRequest());
        subscribe("orders", order.publicToken(), "https://fcm.googleapis.com.evil.test/x").andExpect(status().isBadRequest());
        subscribe("orders", order.publicToken(), "https://updates.push.services.mozilla.com/wpush/v2/abc")
                .andExpect(status().isNoContent());
        assertThat(count()).isEqualTo(2);
        mvc.perform(post("/api/orders/{t}/push-subscribe", order.publicToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"endpoint\":\"" + ENDPOINT + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void atMostFiveBrowsersPerOrder() throws Exception {
        OrderResponse order = order();
        for (int i = 0; i < 5; i++) {
            subscribe("orders", order.publicToken(), ENDPOINT + i).andExpect(status().isNoContent());
        }
        subscribe("orders", order.publicToken(), ENDPOINT + "x").andExpect(status().isConflict());
        assertThat(count()).isEqualTo(5);
    }

    @Test
    void readyIsPushedAfterCommitOthersAreNot() throws Exception {
        OrderResponse order = order();
        subscribe("orders", order.publicToken(), ENDPOINT).andExpect(status().isNoContent());
        long kese = order.venueOrders().get(0).id();

        statusService.accept(kese, 10, "15");
        verify(pushGateway, after(700).never()).send(any(), any());

        statusService.markReady(kese, "15");
        verify(pushGateway, timeout(3000)).send(
                argThat(t -> t.endpoint().equals(ENDPOINT) && t.p256dh().equals("p256dh-key") && t.auth().equals("auth-key")),
                argThat(payload -> payload.contains("\"title\":\"Food City\"") && payload.contains("F-0001")
                        && payload.contains("KESE Чайкана") && payload.contains("\"url\":\"/o/" + order.publicToken() + "\"")));
    }

    @Test
    void goneSubscriptionIsDeleted() throws Exception {
        OrderResponse order = order();
        subscribe("orders", order.publicToken(), ENDPOINT).andExpect(status().isNoContent());
        when(pushGateway.send(any(), any())).thenReturn(410);

        statusService.accept(order.venueOrders().get(0).id(), 10, "15");
        statusService.markReady(order.venueOrders().get(0).id(), "15");

        verify(pushGateway, timeout(3000)).send(any(), any());
        for (int i = 0; i < 30 && count() > 0; i++) {
            Thread.sleep(100);
        }
        assertThat(count()).as("410 Gone — браузер отписался, подписку удаляем").isZero();
    }

    @Test
    void reservationConfirmedIsPushed() throws Exception {
        subscribe("reservations", RESERVATION, ENDPOINT).andExpect(status().isNoContent());

        mvc.perform(post("/internal/notify").header("X-Internal-Key", INTERNAL_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservationToken\":\"" + RESERVATION + "\",\"event\":\"CONFIRMED\",\"lang\":\"ru\"}"))
                .andExpect(status().isAccepted());

        verify(pushGateway, timeout(3000)).send(any(PushTarget.class),
                argThat(payload -> payload.contains("\"url\":\"/b/" + RESERVATION + "\"")));
        subscribe("reservations", "bad", ENDPOINT).andExpect(status().isBadRequest());
    }

    @Test
    void noSubscriptionsNoPush() throws Exception {
        OrderResponse order = order();
        statusService.accept(order.venueOrders().get(0).id(), 10, "15");
        statusService.markReady(order.venueOrders().get(0).id(), "15");
        verify(pushGateway, after(700).never()).send(any(), any());
    }

    private ResultActions subscribe(String subject, String token, String endpoint) throws Exception {
        return mvc.perform(post("/api/" + subject + "/{t}/push-subscribe", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"endpoint\":\"" + endpoint + "\",\"keys\":{\"p256dh\":\"p256dh-key\",\"auth\":\"auth-key\"}}"));
    }

    private int count() {
        return jdbc.queryForObject("SELECT count(*) FROM push_subscription", Integer.class);
    }

    private OrderResponse order() {
        CreateOrderRequest request = new CreateOrderRequest(OrderType.PICKUP, null, false, null, null,
                List.of(new CartItem(101L, 1, List.of(), null), new CartItem(201L, 1, List.of(), null)),
                null, null, "Айгуль", "+996555600001", PaymentMethod.CASH, null, null, true);
        return orderService.create(request, UUID.randomUUID().toString(), Lang.ru, null).order();
    }
}
