package kg.foodcity.core.table;

import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.stereotype.Component;

/**
 * Секретный токен для QR на столе (ТЗ §6.1, BK-03): 24 случайных байта в base64url без «=» → ровно 32 символа
 * из {@code A–Z a–z 0–9 - _}, их можно ставить в адрес /t/{token} без экранирования.
 * <p>
 * Токен — не id и не номер стола: иначе гость мог бы подставить чужой номер и заказать «за другой стол».
 * {@link SecureRandom}, а не {@code Random}: значения обычного Random можно предсказать.
 * Совпадение двух токенов (192 бита случайности) практически невозможно; если всё же случится,
 * UNIQUE (qr_token) в БД не даст сохранить дубль, и запрос получит 409.
 */
@Component
public class QrTokenGenerator {

    private static final int RANDOM_BYTES = 24;

    private final SecureRandom random = new SecureRandom();
    private final Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();

    public String generate() {
        byte[] bytes = new byte[RANDOM_BYTES];
        random.nextBytes(bytes);
        return encoder.encodeToString(bytes);
    }
}
