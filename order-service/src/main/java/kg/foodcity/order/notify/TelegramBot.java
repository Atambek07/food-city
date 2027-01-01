package kg.foodcity.order.notify;

import java.util.ArrayList;
import java.util.List;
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
 * через {@code POST /internal/notify}. {@code /stop} удаляет все подписки чата. Сам long polling включает
 * {@link TelegramConfig}, только если задан токен.
 */
@Component
public class TelegramBot implements LongPollingSingleThreadUpdateConsumer {

    /** Токен — base64url 32 символа (common.yaml {@code Token}); у брони префикс {@code r_}. */
    private static final Pattern START = Pattern.compile("^/start(?:@\\w+)?\\s+(r_)?([A-Za-z0-9_-]{32})\\s*$");
    private static final Pattern STOP = Pattern.compile("^/stop(?:@\\w+)?\\s*$");
    private static final Pattern STATUS = Pattern.compile("^/status(?:@\\w+)?\\s*$");
    private static final Pattern HELP = Pattern.compile("^/help(?:@\\w+)?\\s*$");

    /**
     * Подписок на один чат не больше 20: гостю хватит с запасом (заказы и брони за месяц), а таблицу не забить
     * мусорными {@code /start r_...} (токен брони здесь не проверяется). Мягкий лимит: две параллельные подписки
     * могут дать 21-ю, это не страшно.
     */
    static final int MAX_SUBSCRIPTIONS_PER_CHAT = 20;

    private final OrderRepository orders;
    private final OrderNumberService numbers;
    private final TgSubscriptionRepository subscriptions;
    private final TelegramTexts texts;
    private final ApplicationEventPublisher events;
    private final TgOrderButton orderButton;

    TelegramBot(OrderRepository orders, OrderNumberService numbers, TgSubscriptionRepository subscriptions,
            TelegramTexts texts, ApplicationEventPublisher events, TgOrderButton orderButton) {
        this.orders = orders;
        this.numbers = numbers;
        this.subscriptions = subscriptions;
        this.texts = texts;
        this.events = events;
        this.orderButton = orderButton;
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
        if (STOP.matcher(message.getText()).matches()) {
            subscriptions.deleteByChat(chatId);
            reply = texts.get(userLang, "tg.stop.ok");
        } else if (STATUS.matcher(message.getText()).matches()) {
            events.publishEvent(status(chatId, userLang));
            return;
        } else if (HELP.matcher(message.getText()).matches()) {
            reply = texts.get(userLang, "tg.help");
        } else if (!start.matches()) {
            reply = texts.get(userLang, "tg.start.help");
        } else if (start.group(1) != null) {
            // язык брони здесь неизвестен (бронь в core) — отвечаем на языке Telegram гостя
            reply = subscribe(TgSubscription.SubjectType.RESERVATION, start.group(2), chatId)
                    ? texts.get(userLang, "tg.start.reservation") : texts.get(userLang, "tg.start.limit");
        } else {
            Order order = orders.findByPublicToken(start.group(2)).orElse(null);
            if (order == null) {
                reply = texts.get(userLang, "tg.start.unknown");
            } else if (subscribe(TgSubscription.SubjectType.ORDER, order.getPublicToken(), chatId)) {
                reply = texts.get(order.getLang(), "tg.start.ok", numbers.format(order.getNumber()));
            } else {
                reply = texts.get(order.getLang(), "tg.start.limit");
            }
        }
        events.publishEvent(new TgMessage(chatId, reply));
    }

    /**
     * {@code /status}: заказы, на которые подписан чат (свежие сверху), и сколько броней с уведомлениями. Статус брони
     * живёт в core — здесь только их число. Язык — Telegram гостя: в чате могут быть заказы на разных языках.
     */
    private TgMessage status(long chatId, Lang lang) {
        List<String> orderTokens = subscriptions.findTokens(chatId, TgSubscription.SubjectType.ORDER);
        int reservations = subscriptions.findTokens(chatId, TgSubscription.SubjectType.RESERVATION).size();
        if (orderTokens.isEmpty() && reservations == 0) {
            return new TgMessage(chatId, texts.get(lang, "tg.status.none"));
        }
        StringBuilder reply = new StringBuilder();
        List<TgMessage.Button> buttons = new ArrayList<>();
        List<Order> found = orderTokens.isEmpty() ? List.of() : orders.findByPublicTokenInOrderByIdDesc(orderTokens);
        if (!found.isEmpty()) {
            reply.append(texts.get(lang, "tg.status.title"));
            for (Order order : found) {
                String number = numbers.format(order.getNumber());
                reply.append('\n').append(texts.get(lang, "tg.status.line", number,
                        texts.get(lang, "tg.status." + order.getStatus().name())));
                TgMessage.Button button = orderButton.forOrder(lang, number, order.getPublicToken());
                if (button != null) {
                    buttons.add(button);
                }
            }
        }
        if (reservations > 0) {
            reply.append(reply.isEmpty() ? "" : "\n\n").append(texts.get(lang, "tg.status.reservations", reservations));
        }
        return new TgMessage(chatId, reply.toString(), buttons);
    }

    /** false — лимит чата исчерпан (повторная подписка на тот же токен проходит всегда). */
    private boolean subscribe(TgSubscription.SubjectType type, String token, long chatId) {
        if (!subscriptions.existsBySubjectTypeAndSubjectTokenAndChatId(type, token, chatId)
                && subscriptions.countByChatId(chatId) >= MAX_SUBSCRIPTIONS_PER_CHAT) {
            return false;
        }
        subscriptions.subscribe(type.name(), token, chatId);
        return true;
    }
}
