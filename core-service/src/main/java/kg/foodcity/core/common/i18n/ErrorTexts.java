package kg.foodcity.core.common.i18n;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Тексты ошибок API на кыргызском (AT-01a): код пишет их по-русски, а гость с {@code Accept-Language: kg}
 * получает перевод из {@code i18n/errors-kg.json} — точные строки ({@code exact}) и шаблоны для текстов с
 * числами и названиями ({@code patterns}: регулярка на всю строку → замена с {@code $1}). Нет перевода —
 * русский текст и предупреждение в лог один раз; полноту словаря проверяет {@code ErrorTextsCoverageTest}.
 * Копия есть в order-service (общего модуля нет намеренно, architecture.md §7.2).
 */
@Component
public class ErrorTexts {

    private static final Logger log = LoggerFactory.getLogger(ErrorTexts.class);

    public static final String RESOURCE = "i18n/errors-kg.json";

    private final Map<String, String> exact = new HashMap<>();
    private final List<Map.Entry<Pattern, String>> patterns = new ArrayList<>();
    /** Уже кыргызские тексты (пришли от соседнего сервиса переведёнными) — не переводим и не шумим в лог. */
    private final Set<String> kgValues = new HashSet<>();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    public ErrorTexts(ObjectMapper mapper) {
        try (InputStream in = ErrorTexts.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Нет словаря " + RESOURCE);
            }
            JsonNode root = mapper.readTree(in);
            root.path("exact").properties().forEach(e -> {
                exact.put(e.getKey(), e.getValue().asText());
                kgValues.add(e.getValue().asText());
            });
            root.path("patterns").forEach(p -> patterns.add(Map.entry(Pattern.compile(p.get(0).asText()),
                    p.get(1).asText())));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** {@code Accept-Language} текущего HTTP-запроса — кыргызский? Вне запроса (планировщик) — нет. */
    public static boolean requestIsKg() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) {
            return false;
        }
        return isKg(attrs.getRequest());
    }

    public static boolean isKg(HttpServletRequest request) {
        String value = request.getHeader("Accept-Language");
        if (value == null) {
            return false;
        }
        String lang = value.trim().toLowerCase();
        return lang.startsWith("kg") || lang.startsWith("ky");
    }

    /** Текст на языке текущего запроса. */
    public String localize(String ru) {
        return ru != null && requestIsKg() ? kg(ru) : ru;
    }

    /** Перевод на кыргызский; нет перевода — исходный текст. */
    public String kg(String ru) {
        if (ru == null) {
            return null;
        }
        String found = exact.get(ru);
        if (found != null) {
            return found;
        }
        for (Map.Entry<Pattern, String> p : patterns) {
            Matcher m = p.getKey().matcher(ru);
            if (m.matches()) {
                return m.replaceFirst(p.getValue());
            }
        }
        // соседний сервис уже перевёл (Accept-Language пересылается) — буквы Ө, Ү, Ң есть только в кыргызском
        if (!kgValues.contains(ru) && !ru.matches("(?s).*[өүңӨҮҢ].*") && warned.add(ru)) {
            log.warn("Нет перевода ошибки на кыргызский: {}", ru);
        }
        return ru;
    }

    /** Есть ли перевод (для теста полноты). */
    public boolean has(String ru) {
        return exact.containsKey(ru) || patterns.stream().anyMatch(p -> p.getKey().matcher(ru).matches());
    }
}
