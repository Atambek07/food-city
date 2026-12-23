package kg.foodcity.order.notify;

import java.util.Locale;
import kg.foodcity.order.order.Lang;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

/** Тексты бота на языке заказа: {@code messages.properties} (RU) и {@code messages_kg.properties}. */
@Component
class TelegramTexts {

    private static final Locale KG = Locale.of("kg");

    private final MessageSource messages;

    TelegramTexts(MessageSource messages) {
        this.messages = messages;
    }

    String get(Lang lang, String key, Object... args) {
        return messages.getMessage(key, args, lang == Lang.kg ? KG : Locale.ROOT);
    }
}
