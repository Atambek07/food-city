package kg.foodcity.order.common.security;

import java.security.GeneralSecurityException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** HMAC-SHA256 в hex — подпись callback учебного банка (решение AT-00 №16). */
public final class Hmac {

    private Hmac() {
    }

    public static String sha256Hex(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 недоступен", e);
        }
    }

    /** Ключ из env: пустой ключ = подпись, которую подделает любой. */
    public static byte[] requireKey(String key, String envName) {
        if (key == null || key.isBlank()) {
            throw new IllegalStateException(envName + " не задан: без ключа подпись callback не защищает");
        }
        return key.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
}
