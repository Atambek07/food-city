package kg.foodcity.core.common.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * У каждого текста ошибки API есть кыргызский перевод (AT-01a). Тест читает исходники: тексты исключений
 * ({@code new BadRequestException("…")} и родня), {@code new FieldError(поле, "…")}, сообщения аннотаций
 * валидации ({@code message = "…"}) и тексты {@code problem(…)} обработчика, а также причины у позиций в
 * QuoteService. В составных текстах ({@code "Стол " + number + " занят"}) переменные заменяются на {@code 7} —
 * такой текст должен подойти под шаблон словаря. Новый текст без перевода — тест падает со списком.
 * Копия есть в order-service.
 */
class ErrorTextsCoverageTest {

    private static final Pattern THROW = Pattern.compile(
            "new\\s+((?:BadRequest|Conflict|Forbidden|NotFound|PayloadTooLarge|ServiceUnavailable|TooManyRequests"
                    + "|Unauthorized)Exception|FieldError)\\s*\\(");
    private static final Pattern MESSAGE = Pattern.compile("message(?:\\s*=|\\(\\)\\s*default)\\s*((?:\"(?:[^\"\\\\]|\\\\.)*\"\\s*\\+?\\s*)+)");
    private static final Pattern PROBLEM = Pattern.compile("problem\\(");
    /** В QuoteService причина у позиции — {@code return "…"} или {@code String error = … ? "…" : …}. */
    private static final Pattern RETURN = Pattern.compile("(?:return|\\berror\\s*=)\\s+([^;]*\"[^;]*);");
    private static final Pattern STRING = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern CYRILLIC = Pattern.compile("[А-Яа-яЁё]");
    /** Объявление метода: имя и начало тела. */
    private static final Pattern METHOD = Pattern.compile(
            "(?:private|public|protected|static)[^;{}=]*?\\s(\\w+)\\s*\\(([^)]*)\\)\\s*(?:throws [\\w, .]+)?\\s*\\{");
    /** Вызов метода с аргументами: {@code detail(e, "запасной текст")}. */
    private static final Pattern CALL = Pattern.compile("^\\w+\\s*\\(");

    private final ErrorTexts texts = new ErrorTexts(new ObjectMapper());

    @Test
    void everyApiErrorTextHasKyrgyzTranslation() throws IOException {
        TreeSet<String> missing = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            files.filter(f -> f.toString().endsWith(".java")).forEach(f -> {
                for (String text : texts(read(f), f.getFileName().toString())) {
                    if (!texts.has(text)) {
                        missing.add(text + "   ← " + f.getFileName());
                    }
                }
            });
        }
        assertThat(missing).as("Нет перевода в %s", ErrorTexts.RESOURCE).isEmpty();
    }

    @Test
    void translatesOnlyForKyrgyzRequest() {
        String ru = "Недостаточно прав";
        assertThat(texts.localize(ru)).as("вне запроса — как есть").isEqualTo(ru);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept-Language", "kg");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            assertThat(texts.localize(ru)).isNotEqualTo(ru).isEqualTo(texts.kg(ru));
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    /** Тексты из одного файла: литералы целиком, составные — с {@code 7} вместо переменных. */
    static List<String> texts(String src, String file) {
        List<String> out = new ArrayList<>();
        Matcher m = THROW.matcher(src);
        while (m.find()) {
            List<String> args = args(src, m.end());
            String expr = m.group(1).equals("FieldError") ? (args.size() > 1 ? args.get(1) : "") : first(args);
            out.addAll(variants(resolve(src, expr)));
            // текст из вызова: new NotFoundException(detail(e, "Стол или блюдо не найдены")) — запасной текст
            if (CALL.matcher(expr.strip()).find()) {
                for (String arg : args(expr.strip(), expr.strip().indexOf('(') + 1)) {
                    out.addAll(variants(arg));
                }
            }
        }
        // свои помощники: missing("delivery", "Укажите адрес доставки"), fieldError(ctx, i, "closeTime", "…")
        Matcher decl = METHOD.matcher(src);
        while (decl.find()) {
            String name = decl.group(1);
            String body = body(src, decl.end());
            boolean buildsError = decl.group(2).contains("String") && (body.contains("Exception(")
                    || body.contains("FieldError(") || body.contains("buildConstraintViolationWithTemplate"));
            if (!buildsError) {
                continue;
            }
            Matcher call = Pattern.compile("(?<![\\w.])" + name + "\\s*\\(").matcher(src);
            while (call.find()) {
                if (call.start() == decl.start(1)) {
                    continue;
                }
                for (String arg : args(src, call.end())) {
                    out.addAll(variants(resolve(src, arg)));
                }
            }
        }
        Matcher msg = MESSAGE.matcher(src);
        while (msg.find()) {
            out.addAll(variants(msg.group(1)));
        }
        if (file.equals("GlobalExceptionHandler.java")) {
            Matcher p = PROBLEM.matcher(src);
            while (p.find()) {
                // problem(статус, код, текст, …): текст — любой аргумент-строка, код латиницей отсеется ниже
                for (String arg : args(src, p.end())) {
                    out.addAll(variants(arg));
                }
            }
        }
        if (file.equals("QuoteService.java")) {
            Matcher r = RETURN.matcher(src);
            while (r.find()) {
                out.addAll(variants(r.group(1)));
            }
        }
        out.removeIf(t -> !CYRILLIC.matcher(t).find());
        return out;
    }

    /** Значения выражения: тернарный оператор — каждая ветка; конкатенация — переменные → {@code 7}. */
    static List<String> variants(String expr) {
        List<String> branches = splitTernary(expr.strip());
        List<String> out = new ArrayList<>();
        for (String b : branches) {
            if (!b.contains("\"")) {
                continue;
            }
            StringBuilder text = new StringBuilder();
            for (String part : splitTop(b, '+')) {
                String p = part.strip();
                Matcher s = STRING.matcher(p);
                if (s.matches()) {
                    text.append(unescape(s.group(1)));
                } else {
                    text.append('7');
                }
            }
            out.add(text.toString());
        }
        return out;
    }

    private static List<String> splitTernary(String expr) {
        List<String> q = splitTop(expr, '?');
        if (q.size() < 2) {
            return List.of(expr);
        }
        String rest = String.join("?", q.subList(1, q.size()));
        List<String> c = splitTop(rest, ':');
        List<String> out = new ArrayList<>();
        out.add(c.get(0));
        out.addAll(splitTernary(String.join(":", c.subList(1, c.size()))));
        return out;
    }

    /** Аргументы вызова от позиции после {@code (} до парной {@code )}. */
    private static List<String> args(String src, int from) {
        int depth = 1;
        int i = from;
        boolean inString = false;
        while (i < src.length() && depth > 0) {
            char c = src.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            }
            i++;
        }
        return splitTop(src.substring(from, i - 1), ',');
    }

    /**
     * Константа или переменная вместо текста ({@code new BadRequestException(TOO_BIG)}) — её значение из того же
     * файла: {@code String TOO_BIG = "…"}. Несколько присваиваний — все варианты через тернарный оператор.
     */
    private static String resolve(String src, String expr) {
        String name = expr.strip();
        if (!name.matches("[A-Za-z_]\\w*")) {
            return expr;
        }
        Matcher def = Pattern.compile("(?<![\\w.])" + name + "\\s*=\\s*([^;]*\"[^;]*);").matcher(src);
        List<String> values = new ArrayList<>();
        while (def.find()) {
            values.add(def.group(1));
        }
        return values.isEmpty() ? expr : "x ? " + String.join(" : x ? ", values) + " : 7";
    }

    /** Тело метода от позиции после {@code {} до парной {@code }}. */
    private static String body(String src, int from) {
        int depth = 1;
        int i = from;
        boolean inString = false;
        while (i < src.length() && depth > 0) {
            char c = src.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
            }
            i++;
        }
        return src.substring(from, Math.min(i, src.length()));
    }

    private static String first(List<String> args) {
        return args.isEmpty() ? "" : args.get(0);
    }

    /** Деление по символу вне строк и скобок. */
    private static List<String> splitTop(String s, char sep) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        boolean inString = false;
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
            } else if (c == sep && depth == 0) {
                out.add(s.substring(start, i));
                start = i + 1;
            }
        }
        out.add(s.substring(start));
        return out;
    }

    private static String unescape(String s) {
        return s.replace("\\\"", "\"").replace("\\n", "\n").replace("\\\\", "\\");
    }

    private static String read(Path f) {
        try {
            return Files.readString(f);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
