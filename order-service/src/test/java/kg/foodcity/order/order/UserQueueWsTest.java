package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.TABLE_TOKEN;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.order.dto.CartItem;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.OrderResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * Личная очередь {@code /user/queue/notifications} (ЛР 8) настоящим STOMP-клиентом: вошедший клиент получает смену
 * статуса своего заказа и не получает чужого; без входа и с ролью персонала подписаться нельзя.
 */
class UserQueueWsTest extends OrderApiTestBase {

    private static final String QUEUE = "/user/queue/notifications";
    private static final AtomicInteger PHONES = new AtomicInteger();

    @LocalServerPort
    int port;

    @Autowired
    OrderService orderService;

    @Autowired
    OrderStatusService statusService;

    @Autowired
    SimpUserRegistry userRegistry;

    private final WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
    private final List<StompSession> sessions = new ArrayList<>();

    @BeforeEach
    void setUp() {
        client.setMessageConverter(new MappingJackson2MessageConverter());
    }

    @AfterEach
    void disconnect() {
        for (StompSession session : sessions) {
            try {
                if (session.isConnected()) {
                    session.disconnect();
                }
            } catch (RuntimeException alreadyClosed) {
                // сессия уже закрыта сервером
            }
        }
    }

    @Test
    void customerGetsOwnOrderStatusAndNotSomeoneElses() throws Exception {
        OrderResponse order = create("901");
        BlockingQueue<JsonNode> mine = subscribe("901");
        BlockingQueue<JsonNode> other = subscribe("902");
        long kese = order.venueOrders().get(0).id();

        statusService.accept(kese, 10, "15");

        JsonNode message = next(mine);
        assertThat(message.path("token").asText()).isEqualTo(order.publicToken());
        assertThat(message.path("number").asText()).isEqualTo(order.number());
        assertThat(message.path("status").asText()).isEqualTo("COOKING");
        assertThat(other.poll(500, TimeUnit.MILLISECONDS)).as("чужой клиент ничего не получил").isNull();
    }

    @Test
    void guestAndStaffCannotSubscribe() throws Exception {
        assertThat(subscribeError(null)).isNotBlank();
        assertThat(subscribeError(TestJwt.access("7", "WAITER", Map.of("hallId", 1)))).isNotBlank();
    }

    // ───────────── помощники ─────────────

    private OrderResponse create(String customer) {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0)), table(1)));
        var request = new CreateOrderRequest(OrderType.DINE_IN, TABLE_TOKEN, false, null, null,
                List.of(new CartItem(101L, 1, List.of(), null)),
                "Айбек", "+996555810" + String.format("%03d", PHONES.incrementAndGet()), PaymentMethod.CASH, null,
                null, true);
        Jwt caller = Jwt.withTokenValue("t").header("alg", "HS256").subject(customer).claim("role", "CUSTOMER").build();
        return orderService.create(request, UUID.randomUUID().toString(), Lang.ru, caller).order();
    }

    private StompSession connect(String jwt) throws Exception {
        StompHeaders headers = new StompHeaders();
        if (jwt != null) {
            headers.add("Authorization", "Bearer " + jwt);
        }
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(),
                headers, new StompSessionHandlerAdapter() {
                }).get(5, TimeUnit.SECONDS);
        sessions.add(session);
        return session;
    }

    /** Подписка клиента и ожидание, пока реестр пользователей её увидит. */
    private BlockingQueue<JsonNode> subscribe(String customer) throws Exception {
        BlockingQueue<JsonNode> queue = new LinkedBlockingQueue<>();
        connect(TestJwt.access(customer, "CUSTOMER", Map.of())).subscribe(QUEUE, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return JsonNode.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                queue.add((JsonNode) payload);
            }
        });
        long deadline = System.currentTimeMillis() + 5000;
        while (userRegistry.findSubscriptions(s -> s.getDestination().equals(QUEUE)
                && s.getSession().getUser().getName().equals(customer)).isEmpty()) {
            assertThat(System.currentTimeMillis()).as("подписка не зарегистрирована").isLessThan(deadline);
            Thread.sleep(20);
        }
        return queue;
    }

    private static JsonNode next(BlockingQueue<JsonNode> queue) throws Exception {
        JsonNode message = queue.poll(5, TimeUnit.SECONDS);
        assertThat(message).as("сообщение не пришло").isNotNull();
        return message;
    }

    private String subscribeError(String jwt) throws Exception {
        CompletableFuture<String> error = new CompletableFuture<>();
        StompHeaders headers = new StompHeaders();
        if (jwt != null) {
            headers.add("Authorization", "Bearer " + jwt);
        }
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(),
                headers, new StompSessionHandlerAdapter() {
                    @Override
                    public void handleFrame(StompHeaders headers, Object payload) {
                        error.complete(String.valueOf(headers.getFirst("message")));
                    }
                }).get(5, TimeUnit.SECONDS);
        sessions.add(session);
        session.subscribe(QUEUE, new StompSessionHandlerAdapter() {
        });
        return error.get(5, TimeUnit.SECONDS);
    }
}
