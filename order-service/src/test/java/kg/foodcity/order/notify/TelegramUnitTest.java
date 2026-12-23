package kg.foodcity.order.notify;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kg.foodcity.order.order.Lang;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

/** Тексты бота, включение по токену и безопасные логи (AT-11, по ревью). */
class TelegramUnitTest {

    private static final Pattern ARG = Pattern.compile("\\{(\\d)}");

    /**
     * Каждый ключ рендерится на обоих языках как задуман: все {@code {n}} подставлены, апострофы не съедены
     * MessageFormat (одиночный {@code '} в шаблоне ломает текст). Ключи KG и RU совпадают.
     */
    @Test
    void everyMessageRendersInBothLanguages() throws Exception {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        TelegramTexts texts = new TelegramTexts(source);
        Properties ru = load("messages.properties");
        Properties kg = load("messages_kg.properties");
        assertThat(kg.stringPropertyNames()).isEqualTo(ru.stringPropertyNames());

        Object[] args = {"A0", "A1", "A2"};
        for (Lang lang : Lang.values()) {
            Properties raw = lang == Lang.kg ? kg : ru;
            for (String key : raw.stringPropertyNames()) {
                String pattern = raw.getProperty(key);
                Matcher m = ARG.matcher(pattern);
                String expected = m.replaceAll(r -> "A" + r.group(1));
                assertThat(texts.get(lang, key, args)).as("%s %s", lang, key).isEqualTo(expected);
            }
        }
    }

    @Test
    void botIsEnabledOnlyWithRealToken() {
        assertThat(TelegramEnabled.isEnabled(null)).isFalse();
        assertThat(TelegramEnabled.isEnabled(" ")).isFalse();
        assertThat(TelegramEnabled.isEnabled("change-me")).isFalse();
        assertThat(TelegramEnabled.isEnabled("123456:ABC-def")).isTrue();
    }

    @Test
    void logsHaveNoTokenNoStackAndMaskedChat() {
        String token = "123456:SECRET-token_value";
        String text = TelegramSender.describe(new TelegramApiException("Unable to execute",
                new java.io.IOException("https://api.telegram.org/bot" + token + "/sendMessage timeout")), token);
        assertThat(text).doesNotContain(token).contains("TelegramApiException", "IOException", "timeout");
        assertThat(text).doesNotContain("\tat ");
        assertThat(TelegramSender.mask(123456789L)).isEqualTo("***789");
    }

    private static Properties load(String name) throws Exception {
        Properties properties = new Properties();
        try (var in = new InputStreamReader(TelegramUnitTest.class.getClassLoader().getResourceAsStream(name),
                StandardCharsets.UTF_8)) {
            properties.load(in);
        }
        return properties;
    }
}
