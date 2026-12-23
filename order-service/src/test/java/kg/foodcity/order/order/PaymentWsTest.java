package kg.foodcity.order.order;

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
import com.jayway.jsonpath.JsonPath;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import kg.foodcity.order.common.security.Hmac;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/** Мост оплаты в WebSocket: {@code /topic/payments/{id}} — после коммита, только с token заказа (AT-03 №13). */
class PaymentWsTest extends OrderApiTestBase {

    private static final byte[] SECRET = "test-only-bank-hmac-secret-at-least-32-chars".getBytes(StandardCharsets.UTF_8);

    @LocalServerPort
    int port;

    @Autowired
    SimpleBrokerMessageHandler broker;

    @Autowired
    PaymentService paymentService;

    @Autowired
    PlatformTransactionManager txManager;

    @Autowired
    Clock clock;

    private final WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
    private final List<StompSession> sessions = new ArrayList<>();

    @BeforeEach
    void setUp() {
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
    void paidStatusReachesSubscriberWithToken() throws Exception {
        Online o = createOnline("+996555800001");
        BlockingQueue<JsonNode> page = subscribe(o.paymentId, o.token);

        mvc.perform(post("/bank/api/payments/{id}/confirm", o.bankId)).andExpect(status().isOk());

        JsonNode message = page.poll(5, TimeUnit.SECONDS);
        assertThat(message).as("сообщение не пришло").isNotNull();
        assertThat(message.path("id").asLong()).isEqualTo(o.paymentId);
        assertThat(message.path("status").asText()).isEqualTo("PAID");
        assertThat(message.path("amount").asText()).as("деньги строкой").isEqualTo("940.00");
    }

    @Test
    void rolledBackCallbackIsNotSent() throws Exception {
        Online o = createOnline("+996555800002");
        BlockingQueue<JsonNode> page = subscribe(o.paymentId, o.token);
        byte[] paid = ("{\"bankPaymentId\":\"" + o.bankId + "\",\"merchantRef\":\"" + o.paymentId
                + "\",\"amount\":\"940.00\",\"status\":\"PAID\",\"timestamp\":\"" + OffsetDateTime.now(clock) + "\"}")
                .getBytes(StandardCharsets.UTF_8);

        new TransactionTemplate(txManager).executeWithoutResult(tx -> {
            paymentService.handleCallback(paid, Hmac.sha256Hex(SECRET, paid));
            tx.setRollbackOnly();
        });

        assertThat(page.poll(1, TimeUnit.SECONDS)).as("откат — сообщения нет").isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM payment", String.class)).isEqualTo("PENDING");
    }

    @Test
    void subscriptionWithoutRightTokenIsRejected() throws Exception {
        Online o = createOnline("+996555800003");

        assertThat(subscribeError("/topic/payments/" + o.paymentId, null)).isNotBlank();
        assertThat(subscribeError("/topic/payments/" + o.paymentId, "B".repeat(32))).isNotBlank();
    }

    private record Online(long paymentId, String token, String bankId) {
    }

    private Online createOnline(String phone) throws Exception {
        String body = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(CreateOrderApiTest.dineIn("ONLINE", phone)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long paymentId = ((Integer) JsonPath.read(body, "$.paymentId")).longValue();
        String bankId = jdbc.queryForObject("SELECT provider_ref FROM payment WHERE id = ?", String.class, paymentId);
        return new Online(paymentId, JsonPath.read(body, "$.publicToken"), bankId);
    }

    private StompSession connect(StompSessionHandlerAdapter handler) throws Exception {
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(),
                new StompHeaders(), handler).get(5, TimeUnit.SECONDS);
        sessions.add(session);
        return session;
    }

    private static StompHeaders subscription(String destination, String token) {
        StompHeaders headers = new StompHeaders();
        headers.setDestination(destination);
        if (token != null) {
            headers.add("token", token);
        }
        return headers;
    }

    /** Подписка и ожидание, пока брокер её зарегистрирует: иначе событие могло бы уйти раньше подписки. */
    private BlockingQueue<JsonNode> subscribe(long paymentId, String token) throws Exception {
        String destination = "/topic/payments/" + paymentId;
        BlockingQueue<JsonNode> queue = new LinkedBlockingQueue<>();
        SimpMessageHeaderAccessor probe = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        probe.setDestination(destination);
        var message = MessageBuilder.createMessage(new byte[0], probe.getMessageHeaders());
        // id платежей сбрасываются между тестами: старая подписка на тот же адрес могла ещё не закрыться
        int before = broker.getSubscriptionRegistry().findSubscriptions(message).size();
        connect(new StompSessionHandlerAdapter() {
        }).subscribe(subscription(destination, token), new StompFrameHandler() {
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
        while (broker.getSubscriptionRegistry().findSubscriptions(message).size() <= before) {
            assertThat(System.currentTimeMillis()).as("подписка не зарегистрирована").isLessThan(deadline);
            Thread.sleep(20);
        }
        return queue;
    }

    /** Подписка, которую сервер отклоняет: возвращает текст кадра ERROR. */
    private String subscribeError(String destination, String token) throws Exception {
        CompletableFuture<String> error = new CompletableFuture<>();
        StompSession session = connect(new StompSessionHandlerAdapter() {
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                error.complete(String.valueOf(headers.getFirst("message")));
            }
        });
        session.subscribe(subscription(destination, token), new StompSessionHandlerAdapter() {
        });
        return error.get(5, TimeUnit.SECONDS);
    }
}
