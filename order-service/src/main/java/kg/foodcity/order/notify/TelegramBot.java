package kg.foodcity.order.notify;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.Order;
import kg.foodcity.order.order.OrderRepository;
import kg.foodcity.order.order.OrderNumberService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.telegram.telegrambots.longpolling.util.LongPollingSingleThreadUpdateConsumer;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.message.Message;

/**
 * Обработчик сообщений бота (ТЗ §12). Гость открывает {@code t.me/<bot>?start=<token>} со страницы заказа, Telegram
 * присылает {@code /start <token>} — чат подписывается на заказ. Бронь: {@code /start r_<token>} (ссылку строит core,
 * AT-10); бронь живёт в core, поэтому её токен здесь не проверяется — уведомления по нему придут только от core
 * через {@code POST /internal/notify}. Сам long polling включает {@link TelegramConfig}, только если задан токен.
 */
@Component
public class TelegramBot implements LongPollingSingleThreadUpdateConsumer {

    /** Токен — base64url 32 символа (common.yaml {@code Token}); у брони префикс {@code r_}. */
    private static final Pattern START = Pattern.compile("^/start(?:@\\w+)?\\s+(r_)?([A-Za-z0-9_-]{32})\\s*$");
    static final String RESERVATION_PREFIX = "r_";

    private final OrderRepository orders;
    private final OrderNumberService numbers;
    private final TgSubscriptionRepository subscriptions;
    private final TelegramTexts texts;
    private final ApplicationEventPublisher events;

    TelegramBot(OrderRepository orders, OrderNumberService numbers, TgSubscriptionRepository subscriptions,
            TelegramTexts texts, ApplicationEventPublisher events) {
        this.orders = orders;
        this.numbers = numbers;
        this.subscriptions = subscriptions;
        this.texts = texts;
        this.events = events;
    }

    @Override
    @Transactional
    public void consume(Update update) {
        if (!update.hasMessage() || !update.getMessage().hasText()) {
            return;
        }
        Message message = update.getMessage();
        long chatId = message.getChatId();
        // язык до подписки — язык Telegram гостя (ky → kg), после — язык заказа
        Lang userLang = Lang.fromHeader(message.getFrom() == null ? null : message.getFrom().getLanguageCode());
        Matcher start = START.matcher(message.getText());
        String reply;
        if (!start.matches()) {
            reply = texts.get(userLang, "tg.start.help");
        } else if (start.group(1) != null) {
            subscriptions.subscribe(TgSubscription.SubjectType.RESERVATION.name(), start.group(2), chatId);
            reply = texts.get(userLang, "tg.start.reservation");
        } else {
            Order order = orders.findByPublicToken(start.group(2)).orElse(null);
            if (order == null) {
                reply = texts.get(userLang, "tg.start.unknown");
            } else {
                subscriptions.subscribe(TgSubscription.SubjectType.ORDER.name(), order.getPublicToken(), chatId);
                reply = texts.get(order.getLang(), "tg.start.ok", numbers.format(order.getNumber()));
            }
        }
        events.publishEvent(new TgMessage(chatId, reply));
    }
}
