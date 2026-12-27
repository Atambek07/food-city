package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.TABLE_TOKEN;
import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.TestcontainersConfiguration;
import kg.foodcity.order.order.client.CoreClient;
import kg.foodcity.order.order.dto.CreateOrderRequest;
import kg.foodcity.order.order.dto.OrderResponse;
import kg.foodcity.order.order.dto.CartItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * Настоящий STOMP-клиент против запущенного сервера: события приходят в {@code /topic/orders/{token}} и
 * {@code /topic/kitchen/{venueId}} только после коммита, чужая точка на топик кухни не подпишется.
 * KESE — точка 1, Tez Tez — точка 2 (CoreFixtures).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class OrderWsTest {

    private static final String COOK = "15";
    private static final java.util.concurrent.atomic.AtomicInteger PHONES =
            new java.util.concurrent.atomic.AtomicInteger();

    @LocalServerPort
    int port;

    @Autowired
    OrderService orderService;

    @Autowired
    OrderStatusService statusService;

    @Autowired
    SimpleBrokerMessageHandler broker;

    @Autowired
    PlatformTransactionManager txManager;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    CoreClient coreClient;

    private final WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
    private final List<StompSession> sessions = new java.util.ArrayList<>();

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE orders, order_counter RESTART IDENTITY CASCADE");
        jdbc.update("UPDATE setting SET value = 'true' WHERE key = 'guest.qr_ordering.enabled'");
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), table(1)));
        client.setMessageConverter(new MappingJackson2MessageConverter());
    }

    @AfterEach
    void disconnect() {
        // сервер мог закрыть сессию сам (отказ в подписке) между isConnected и disconnect — это не ошибка теста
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
    void statusChangeReachesGuestAndOnlyOwnKitchen() throws Exception {
        OrderResponse order = create(PaymentMethod.CASH);
        long kese = order.venueOrders().get(0).id();
        BlockingQueue<JsonNode> guest = subscribe(connect(null), "/topic/orders/" + order.publicToken());
        BlockingQueue<JsonNode> keseKitchen = subscribe(connect(cook(1)), "/topic/kitchen/1");
        BlockingQueue<JsonNode> tezKitchen = subscribe(connect(cook(2)), "/topic/kitchen/2");

        statusService.accept(kese, 12, COOK);

        JsonNode toGuest = next(guest);
        assertThat(toGuest.path("publicToken").asText()).isEqualTo(order.publicToken());
        assertThat(toGuest.path("venueOrders").get(0).path("status").asText()).isEqualTo("COOKING");
        assertThat(toGuest.path("phone").asText()).as("персональные данные маскируются").startsWith("+996 ***");
        JsonNode ticket = next(keseKitchen);
        assertThat(ticket.path("id").asLong()).isEqualTo(kese);
        assertThat(ticket.path("status").asText()).isEqualTo("COOKING");
        assertThat(ticket.path("etaMinutes").asInt()).isEqualTo(12);
        assertThat(ticket.path("orderNumber").asText()).isEqualTo("F-0001");
        assertThat(ticket.path("subtotal").asText()).as("деньги строкой").isEqualTo("350.00");
        assertThat(keseKitchen.poll(300, TimeUnit.MILLISECONDS)).as("одно сообщение на переход").isNull();
        assertThat(tezKitchen.poll(100, TimeUnit.MILLISECONDS)).as("подзаказ Tez Tez не менялся").isNull();
    }

    @Test
    void rolledBackChangeIsNotSent() throws Exception {
        OrderResponse order = create(PaymentMethod.CASH);
        long kese = order.venueOrders().get(0).id();
        BlockingQueue<JsonNode> guest = subscribe(connect(null), "/topic/orders/" + order.publicToken());
        BlockingQueue<JsonNode> kitchen = subscribe(connect(cook(1)), "/topic/kitchen/1");

        new TransactionTemplate(txManager).executeWithoutResult(tx -> {
            statusService.accept(kese, 12, COOK);
            tx.setRollbackOnly();
        });

        assertThat(guest.poll(1, TimeUnit.SECONDS)).as("откат — гость ничего не получил").isNull();
        assertThat(kitchen.poll(100, TimeUnit.MILLISECONDS)).isNull();
        statusService.accept(kese, 12, COOK);
        assertThat(next(guest).path("venueOrders").get(0).path("status").asText()).isEqualTo("COOKING");
    }

    @Test
    void boardGetsWholeBoardAfterCommitOnly() throws Exception {
        BlockingQueue<JsonNode> board = subscribe(connect(null), "/topic/board");

        OrderResponse order = create(PaymentMethod.CASH);
        JsonNode created = next(board);
        assertThat(created.path("preparing")).hasSize(2);
        assertThat(created.path("preparing").get(0).path("orderNumber").asText()).isEqualTo("F-0001");
        assertThat(created.path("ready")).isEmpty();

        long kese = order.venueOrders().get(0).id();
        statusService.accept(kese, 12, COOK);
        next(board);
        new TransactionTemplate(txManager).executeWithoutResult(tx -> {
            statusService.markReady(kese, COOK);
            tx.setRollbackOnly();
        });
        assertThat(board.poll(1, TimeUnit.SECONDS)).as("откат — табло не меняется").isNull();

        statusService.markReady(kese, COOK);
        JsonNode ready = next(board);
        assertThat(ready.path("ready")).hasSize(1);
        assertThat(ready.path("ready").get(0).path("venueId").asLong()).isEqualTo(1);
        assertThat(ready.path("ready").get(0).path("venueName").path("ru").asText()).isEqualTo("KESE Чайкана");
        assertThat(ready.path("preparing")).hasSize(1);
        assertThat(ready.toString()).as("без персональных данных").doesNotContain("Айбек", "+996");
    }

    @Test
    void newOrderAppearsInKitchenButUnpaidOnlineOnlyAfterPayment() throws Exception {
        BlockingQueue<JsonNode> kitchen = subscribe(connect(cook(1)), "/topic/kitchen/1");

        create(PaymentMethod.CASH);
        assertThat(next(kitchen).path("status").asText()).as("кассовый заказ сразу на кухне").isEqualTo("NEW");

        OrderResponse online = create(PaymentMethod.ONLINE);
        assertThat(kitchen.poll(500, TimeUnit.MILLISECONDS)).as("онлайн ждёт оплаты — кухне не показываем").isNull();
        statusService.markPaid(online.id(), OrderStatusService.SYSTEM);
        JsonNode paid = next(kitchen);
        assertThat(paid.path("orderId").asLong()).isEqualTo(online.id());
        assertThat(paid.path("status").asText()).isEqualTo("NEW");
        assertThat(paid.path("paymentStatus").asText()).isEqualTo("PAID");
    }

    @Test
    void partialStationReadinessIsSentToKitchen() throws Exception {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0),
                CoreFixtures.item(1, 102, 1, "Салат", "Салат", Station.COLD, "200.00", 5)), table(1)));
        OrderResponse order = create(PaymentMethod.CASH);
        long kese = order.venueOrders().get(0).id();
        statusService.accept(kese, 12, COOK);
        BlockingQueue<JsonNode> kitchen = subscribe(connect(cook(1)), "/topic/kitchen/1");

        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/kitchen/orders/" + kese + "/ready?station=HOT"))
                .header("Authorization", "Bearer " + cook(1)).POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode ticket = next(kitchen);
        assertThat(ticket.path("status").asText()).isEqualTo("COOKING");
        assertThat(ticket.path("items").get(0).path("readyAt").isNull()).as("горячий цех готов").isFalse();
        assertThat(ticket.path("items").get(1).path("readyAt").isNull()).as("холодный ещё нет").isTrue();
    }

    @Test
    void guestCancellingUnpaidOnlineOrderIsNotSentToKitchen() throws Exception {
        OrderResponse online = create(PaymentMethod.ONLINE);
        BlockingQueue<JsonNode> guest = subscribe(connect(null), "/topic/orders/" + online.publicToken());
        BlockingQueue<JsonNode> kitchen = subscribe(connect(cook(1)), "/topic/kitchen/1");

        orderService.cancelByGuest(online.publicToken());

        assertThat(next(guest).path("status").asText()).isEqualTo("CANCELLED");
        assertThat(kitchen.poll(500, TimeUnit.MILLISECONDS)).as("кухня этот подзаказ не видела").isNull();
    }

    @Test
    void foreignCookAndGuestCannotSubscribeToKitchen() throws Exception {
        // причину отказа проверяет StompAuthInterceptorTest; здесь — что сервер отвечает кадром ERROR
        assertThat(subscribeError(cook(2), "/topic/kitchen/1")).isNotBlank();
        assertThat(subscribeError(null, "/topic/kitchen/1")).isNotBlank();
        assertThat(subscribeError(cook(1), "/topic/kitchen/*")).isNotBlank();
    }

    @Test
    void badTokenIsRejectedOnConnect() {
        CompletableFuture<StompSession> session = client.connectAsync("ws://localhost:" + port + "/ws",
                new WebSocketHttpHeaders(), headers("Bearer not-a-jwt"), new StompSessionHandlerAdapter() {
                });
        assertThat(session).failsWithin(5, TimeUnit.SECONDS);
    }

    private OrderResponse create(PaymentMethod method) {
        var request = new CreateOrderRequest(OrderType.DINE_IN, TABLE_TOKEN, true, null, null,
                List.of(new CartItem(101L, 1, List.of(), null), new CartItem(201L, 1, List.of(), null)), null, null,
                "Айбек", "+996555400" + String.format("%03d", PHONES.incrementAndGet()), method, null, null, true);
        return orderService.create(request, UUID.randomUUID().toString(), Lang.ru, null).order();
    }

    private static String cook(long venueId) {
        return TestJwt.access(COOK, "COOK", Map.of("venueId", venueId));
    }

    private StompSession connect(String jwt) throws Exception {
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(),
                headers(jwt == null ? null : "Bearer " + jwt), new StompSessionHandlerAdapter() {
                }).get(5, TimeUnit.SECONDS);
        sessions.add(session);
        return session;
    }

    private static StompHeaders headers(String authorization) {
        StompHeaders headers = new StompHeaders();
        if (authorization != null) {
            headers.add("Authorization", authorization);
        }
        return headers;
    }

    /** Подписка и ожидание, пока брокер её зарегистрирует: иначе событие могло бы уйти раньше подписки. */
    private BlockingQueue<JsonNode> subscribe(StompSession session, String destination) throws Exception {
        BlockingQueue<JsonNode> queue = new LinkedBlockingQueue<>();
        SimpMessageHeaderAccessor probe = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        probe.setDestination(destination);
        var message = MessageBuilder.createMessage(new byte[0], probe.getMessageHeaders());
        // счёт до SUBSCRIBE: иначе брокер мог успеть зарегистрировать подписку раньше и ожидание висело бы 5 с
        int before = broker.getSubscriptionRegistry().findSubscriptions(message).size();
        session.subscribe(destination, new StompFrameHandler() {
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
        while (broker.getSubscriptionRegistry().findSubscriptions(message).size() == before) {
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

    /** Подписка, которую сервер отклоняет: возвращает текст кадра ERROR. */
    private String subscribeError(String jwt, String destination) throws Exception {
        CompletableFuture<String> error = new CompletableFuture<>();
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(),
                headers(jwt == null ? null : "Bearer " + jwt), new StompSessionHandlerAdapter() {
                    @Override
                    public void handleFrame(StompHeaders headers, Object payload) {
                        error.complete(String.valueOf(headers.getFirst("message")));
                    }

                    // сервер после ERROR закрывает соединение; иногда клиент видит сначала закрытие, а не кадр —
                    // это тот же отказ в подписке (в CI тест из-за этого падал по таймауту)
                    @Override
                    public void handleTransportError(StompSession session, Throwable exception) {
                        error.complete("соединение закрыто: " + exception.getMessage());
                    }
                }).get(5, TimeUnit.SECONDS);
        sessions.add(session);
        session.subscribe(destination, new StompSessionHandlerAdapter() {
        });
        return error.get(5, TimeUnit.SECONDS);
    }
}
