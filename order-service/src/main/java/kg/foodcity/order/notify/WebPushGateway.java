package kg.foodcity.order.notify;

import java.security.GeneralSecurityException;
import java.security.Security;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import org.apache.http.HttpResponse;
import org.bouncycastle.jce.provider.BouncyCastleProvider;

/**
 * Web Push через {@code nl.martijndwars:web-push}: VAPID-подпись (ключи из env) и шифрование тела aes128gcm
 * (RFC 8291). Создаётся в {@link PushConfig}, только если заданы оба ключа. {@code subject} — контакт для
 * сервисов браузеров: адрес сайта, не почта.
 */
public class WebPushGateway implements PushGateway {

    private static final int TTL_SECONDS = 3600;

    private final PushService service;

    public WebPushGateway(String publicKey, String privateKey, String subject) throws GeneralSecurityException {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        this.service = new PushService(publicKey, privateKey, subject);
    }

    @Override
    public int send(PushTarget target, String payload) throws Exception {
        Notification notification = new Notification(target.endpoint(), target.p256dh(), target.auth(),
                payload.getBytes(java.nio.charset.StandardCharsets.UTF_8), TTL_SECONDS);
        HttpResponse response = service.send(notification, nl.martijndwars.webpush.Encoding.AES128GCM);
        return response.getStatusLine().getStatusCode();
    }
}
