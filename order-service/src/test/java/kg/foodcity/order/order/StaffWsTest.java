package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.TABLE_TOKEN;
import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import kg.foodcity.order.payment.Payment;
import kg.foodcity.order.payment.PaymentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * Топики официанта и кассы (AT-07) настоящим STOMP-клиентом: «готово» и «оплачено» доходят официанту своего зала и
 * не доходят в чужой, касса получает полный заказ. Залы как в CoreFixtures.table(floor): hallId = этаж.
 */
class StaffWsTest extends OrderApiTestBase {

    private static final AtomicInteger PHONES = new AtomicInteger();

    @LocalServerPort
    int port;

    @Autowired
    OrderService orderService;

    @Autowired
    OrderStatusService statusService;

    @Autowired
    PaymentService paymentService;

    @Autowired
    SimpleBrokerMessageHandler broker;

    private final WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
    private final List<StompSession> sessions = new ArrayList<>();

    @BeforeEach
    void setUp() {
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
    void staffChatAndCoverSendOnlyKindAndId() throws Exception {
        var sender = subscribe(connect(waiter(1)), "/topic/staff/7");
        var recipient = subscribe(connect(TestJwt.access("60", "WAITER", Map.of("hallId", 1))), "/topic/staff/60");
        var common = subscribe(connect(waiter(1)), "/topic/staff-chat");
        String auth = "Bearer " + waiter(1);
        mvc.perform(post("/api/staff/chat").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Всем\"}"))
                .andExpect(status().isCreated());
        assertSignal(next(common), "chat");
        mvc.perform(post("/api/staff/chat").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Личное\",\"toUserId\":60}"))
                .andExpect(status().isCreated());
        JsonNode personal = next(recipient);
        assertSignal(personal, "chat");
        assertThat(next(sender)).isEqualTo(personal);
        mvc.perform(post("/api/staff/shifts/break/start").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"substituteUserId\":60}"))
                .andExpect(status().isOk());
        JsonNode start = next(recipient);
        assertSignal(start, "cover");
        mvc.perform(post("/api/staff/shifts/break/end").header("Authorization", auth)).andExpect(status().isOk());
        assertThat(next(recipient)).isEqualTo(start);
        assertThat(common).isEmpty();
    }

    private static void assertSignal(JsonNode signal, String kind) {
        assertThat(signal.size()).isEqualTo(2);
        assertThat(signal.path("kind").asText()).isEqualTo(kind);
        assertThat(signal.path("id").asLong()).isPositive();
    }

    @Test
    void readyAndPaidReachOwnHallOnlyAndCashierGetsFullOrder() throws Exception {
        OrderResponse order = create(1, true);
        long kese = order.venueOrders().get(0).id();
        statusService.accept(kese, 10, "15");
        BlockingQueue<JsonNode> hall1 = subscribe(connect(waiter(1)), "/topic/waiter/1");
        BlockingQueue<JsonNode> hall3 = subscribe(connect(waiter(3)), "/topic/waiter/3");
        BlockingQueue<JsonNode> cashier = subscribe(connect(TestJwt.access("50", "CASHIER", Map.of())),
                "/topic/cashier");

        statusService.markReady(kese, "15");

        JsonNode ready = next(hall1);
        assertThat(ready.path("id").asLong()).isEqualTo(kese);
        assertThat(ready.path("status").asText()).isEqualTo("READY");
        assertThat(ready.path("tableNumber").asText()).isEqualTo("1-07");
        JsonNode full = next(cashier);
        assertThat(full.path("id").asLong()).isEqualTo(order.id());
        assertThat(full.path("customerName").asText()).as("касса видит гостя").isEqualTo("Айбек");
        assertThat(full.path("phone").asText()).startsWith("+996555800");

        paymentService.markPaidOnSite(order.id(), Payment.Method.CASH, "7", 1L);

        List<JsonNode> paid = List.of(next(hall1), next(hall1));
        assertThat(paid).allSatisfy(t -> assertThat(t.path("paymentStatus").asText()).isEqualTo("PAID"));
        assertThat(next(cashier).path("paymentStatus").asText()).isEqualTo("PAID");
        assertThat(hall3.poll(500, TimeUnit.MILLISECONDS)).as("чужой зал ничего не получил").isNull();
    }

    @Test
    void pickupByGuestIsNotSentToWaiter() throws Exception {
        OrderResponse order = create(1, false);
        long kese = order.venueOrders().get(0).id();
        statusService.accept(kese, 10, "15");
        BlockingQueue<JsonNode> hall1 = subscribe(connect(waiter(1)), "/topic/waiter/1");

        statusService.markReady(kese, "15");

        assertThat(hall1.poll(500, TimeUnit.MILLISECONDS)).as("«Заберу сам» — гость идёт к выдаче").isNull();
    }

    @Test
    void waiterCannotSubscribeToOtherHallAndOthersCannotSubscribeToCashier() throws Exception {
        assertThat(subscribeError(waiter(1), "/topic/waiter/3")).isNotBlank();
        assertThat(subscribeError(waiter(1), "/topic/cashier")).isNotBlank();
        assertThat(subscribeError(null, "/topic/cashier")).isNotBlank();
    }

    // ───────────── помощники ─────────────

    private OrderResponse create(int floor, boolean serveToTable) {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), table(floor)));
        var request = new CreateOrderRequest(OrderType.DINE_IN, TABLE_TOKEN, serveToTable, null, null,
                List.of(new CartItem(101L, 1, List.of(), null), new CartItem(201L, 1, List.of(), null)), null, null,
                "Айбек", "+996555800" + String.format("%03d", PHONES.incrementAndGet()), PaymentMethod.CASH, null,
                null, true);
        return orderService.create(request, UUID.randomUUID().toString(), Lang.ru, null).order();
    }

    private static String waiter(long hall) {
        return TestJwt.access("7", "WAITER", Map.of("hallId", hall));
    }

    private StompSession connect(String jwt) throws Exception {
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(),
                headers(jwt), new StompSessionHandlerAdapter() {
                }).get(5, TimeUnit.SECONDS);
        sessions.add(session);
        return session;
    }

    private static StompHeaders headers(String jwt) {
        StompHeaders headers = new StompHeaders();
        if (jwt != null) {
            headers.add("Authorization", "Bearer " + jwt);
        }
        return headers;
    }

    /** Подписка и ожидание, пока брокер её зарегистрирует (как в OrderWsTest). */
    private BlockingQueue<JsonNode> subscribe(StompSession session, String destination) throws Exception {
        BlockingQueue<JsonNode> queue = new LinkedBlockingQueue<>();
        SimpMessageHeaderAccessor probe = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        probe.setDestination(destination);
        var message = MessageBuilder.createMessage(new byte[0], probe.getMessageHeaders());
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

    private String subscribeError(String jwt, String destination) throws Exception {
        CompletableFuture<String> error = new CompletableFuture<>();
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(),
                headers(jwt), new StompSessionHandlerAdapter() {
                    @Override
                    public void handleFrame(StompHeaders headers, Object payload) {
                        error.complete(String.valueOf(headers.getFirst("message")));
                    }
                }).get(5, TimeUnit.SECONDS);
        sessions.add(session);
        session.subscribe(destination, new StompSessionHandlerAdapter() {
        });
        return error.get(5, TimeUnit.SECONDS);
    }
}
