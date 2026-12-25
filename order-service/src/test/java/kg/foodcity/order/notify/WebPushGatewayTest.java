package kg.foodcity.order.notify;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Security;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;
import org.bouncycastle.jce.interfaces.ECPrivateKey;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Настоящая библиотека web-push против локального «сервиса браузера»: запрос подписан VAPID, тело зашифровано
 * aes128gcm (текста уведомления в нём нет), код ответа сервиса возвращается как есть (410 → подписку удалят).
 */
class WebPushGatewayTest {

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    private HttpServer server;
    private final AtomicReference<Captured> captured = new AtomicReference<>();
    private volatile int answer = 201;

    record Captured(String method, String encoding, String authorization, String ttl, byte[] body) {
    }

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/push", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            captured.set(new Captured(exchange.getRequestMethod(),
                    exchange.getRequestHeaders().getFirst("Content-Encoding"),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("TTL"), body));
            exchange.sendResponseHeaders(answer, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsSignedEncryptedPushAndReturnsStatus() throws Exception {
        KeyPair vapid = keyPair();
        KeyPair browser = keyPair();
        byte[] auth = new byte[16];
        new SecureRandom().nextBytes(auth);
        WebPushGateway gateway = new WebPushGateway(publicKey(vapid), privateKey(vapid), "https://foodcity.test");
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/push";
        PushTarget target = new PushTarget(1, endpoint, publicKey(browser), B64.encodeToString(auth));
        String payload = "{\"title\":\"Food City\",\"body\":\"F-0001 готов\"}";

        assertThat(gateway.send(target, payload)).isEqualTo(201);

        Captured request = captured.get();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.encoding()).isEqualTo("aes128gcm");
        assertThat(request.authorization()).startsWith("vapid t=").contains("k=" + publicKey(vapid));
        assertThat(request.ttl()).isEqualTo("3600");
        assertThat(new String(request.body(), StandardCharsets.UTF_8)).doesNotContain("F-0001");
        assertThat(request.body().length).isGreaterThan(payload.getBytes(StandardCharsets.UTF_8).length);

        answer = 410;
        assertThat(gateway.send(target, payload)).as("браузер отписался").isEqualTo(410);
    }

    private static KeyPair keyPair() throws Exception {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("ECDH", BouncyCastleProvider.PROVIDER_NAME);
        generator.initialize(new ECGenParameterSpec("prime256v1"));
        return generator.generateKeyPair();
    }

    /** Публичный ключ P-256 в несжатом виде (65 байт), base64url — как в VAPID и PushSubscription.p256dh. */
    private static String publicKey(KeyPair pair) {
        return B64.encodeToString(((ECPublicKey) pair.getPublic()).getQ().getEncoded(false));
    }

    /** Приватный ключ — 32 байта d, base64url. */
    private static String privateKey(KeyPair pair) {
        byte[] d = ((ECPrivateKey) pair.getPrivate()).getD().toByteArray();
        byte[] fixed = new byte[32];
        System.arraycopy(d, Math.max(0, d.length - 32), fixed, Math.max(0, 32 - d.length), Math.min(32, d.length));
        return B64.encodeToString(fixed);
    }
}
