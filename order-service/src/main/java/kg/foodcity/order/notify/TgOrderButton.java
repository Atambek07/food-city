package kg.foodcity.order.notify;

import java.util.List;
import kg.foodcity.order.common.config.AppProperties;
import kg.foodcity.order.order.Lang;
import org.springframework.stereotype.Component;

/**
 * Кнопка «Открыть заказ» → страница заказа на сайте ({@code /o/<publicToken>}, та же, что по ссылке после оформления).
 * Адрес не https (локальная разработка) — кнопки нет: Telegram отклонил бы всё сообщение.
 */
@Component
class TgOrderButton {

    private final String siteUrl;
    private final TelegramTexts texts;

    TgOrderButton(AppProperties app, TelegramTexts texts) {
        String url = app.telegram() == null ? null : app.telegram().siteUrl();
        this.siteUrl = url != null && url.startsWith("https://") ? url.replaceAll("/+$", "") : null;
        this.texts = texts;
    }

    /** Одна кнопка или пустой список. */
    List<TgMessage.Button> forOrder(Lang lang, String publicToken) {
        return siteUrl == null ? List.of()
                : List.of(new TgMessage.Button(texts.get(lang, "tg.button.order"), siteUrl + "/o/" + publicToken));
    }

    /** Для {@code /status}: кнопка на каждый заказ, подпись с номером. */
    TgMessage.Button forOrder(Lang lang, String number, String publicToken) {
        return siteUrl == null ? null
                : new TgMessage.Button(texts.get(lang, "tg.button.orderNumber", number), siteUrl + "/o/" + publicToken);
    }
}
