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

    /**
     * Секрет из env, пригодный для защиты: не пустой, не плейсхолдер {@code change-me} из .env.example и не
     * короче 32 символов (короткий подбирается перебором). Иначе сервис не стартует.
     */
    public static byte[] requireKey(String key, String envName) {
        if (key == null || key.isBlank() || key.strip().equalsIgnoreCase("change-me") || key.length() < 32) {
            throw new IllegalStateException(envName + " не задан, равен change-me или короче 32 символов: "
                    + "сгенерируйте, например, openssl rand -base64 48");
        }
        return key.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
}
