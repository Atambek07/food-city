package kg.foodcity.order.order;

import java.util.UUID;

import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.response;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import kg.foodcity.order.TestJwt;
import kg.foodcity.order.common.security.InternalKeyFilter;
import kg.foodcity.order.notify.TelegramBot;
import kg.foodcity.order.notify.TelegramSender;
import kg.foodcity.order.notify.TgMessage;
import kg.foodcity.order.notify.TgSubscriptionCleanup;
import kg.foodcity.order.notify.TgSubscriptionRepository;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.chat.Chat;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.generics.TelegramClient;

/**
 * Telegram-бот и табло (ТЗ §12, С10; AT-11). Bot API — mock {@code telegramClient} из основы; токена в тестах нет,
 * поэтому long polling не запущен. Плов KESE (точка 1) + пицца Tez Tez (точка 2), CoreFixtures.
 */
class TelegramBoardApiTest extends OrderApiTestBase {

    private static final String CASHIER = TestJwt.access("50", "CASHIER", Map.of());
    private static final String INTERNAL_KEY = "test-only-internal-key-at-least-32-chars";
    private static final long CHAT = 777L;

    @Autowired
    TelegramBot bot;

    @Autowired
    OrderStatusService statusService;

    @Autowired
    PlatformTransactionManager txManager;

    @Autowired
    ApplicationContext context;

    @Autowired
    TgSubscriptionRepository subscriptions;

    @Autowired
    TgSubscriptionCleanup cleanup;

    @BeforeEach
    void coreAnswers() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), null));
    }

    @Test
    void botIsOffWithoutToken() {
        assertThat(context.getBeanNamesForType(TelegramBotsLongPollingApplication.class)).isEmpty();
        // без клиента Bot API отправка молча пропускается
        TelegramSender sender = new TelegramSender(new StaticListableBeanFactory().getBeanProvider(TelegramClient.class),
                subscriptions, "");
        sender.send(new TgMessage(CHAT, "тест"));
    }

    @Test
    void startSubscribesOnceAndRepliesInOrderLanguage() throws Exception {
        String token = token(order("kg"));

        bot.consume(update("/start " + token));
        bot.consume(update("/start " + token));

        assertThat(jdbc.queryForMap("SELECT subject_type, subject_token, chat_id FROM tg_subscription"))
                .containsEntry("subject_type", "ORDER").containsEntry("subject_token", token)
                .containsEntry("chat_id", CHAT);
        assertThat(count()).as("повторный /start не дублирует").isEqualTo(1);
        verify(telegramClient, timeout(3000).times(2)).execute(sent("F-0001 буйрутмасына жазылдыңыз"));
    }

    @Test
    void statusListsSubscribedOrdersAndReservationsAndHelpListsCommands() throws Exception {
        bot.consume(update("/status"));
        verify(telegramClient, timeout(3000)).execute(sent("Подписок нет"));

        String token = token(order("ru"));
        bot.consume(update("/start " + token));
        bot.consume(update("/start r_" + "G".repeat(32)));
        bot.consume(update("/status"));
        verify(telegramClient, timeout(3000)).execute(sentWithButton("F-0001 — готовится",
                "https://foodcity.test/o/" + token));
        verify(telegramClient, timeout(3000)).execute(sent("Брони с уведомлениями: 1"));

        bot.consume(update("/help"));
        verify(telegramClient, timeout(3000)).execute(sent("/status — статус"));
    }

    @Test
    void cancelledOrderIsReportedWithOrderButton() throws Exception {
        long id = id(order("ru"));
        bot.consume(update("/start " + token(id)));
        mvc.perform(post("/api/cashier/orders/{id}/cancel", id).header("Authorization", "Bearer " + CASHIER)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Гость ушёл\"}"))
                .andExpect(status().isOk());
        verify(telegramClient, timeout(3000)).execute(sentWithButton("F-0001 отменён",
                "https://foodcity.test/o/" + token(id)));
    }

    @Test
    void unknownTokenAndReservationStart() throws Exception {
        bot.consume(update("/start AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"));
        assertThat(count()).isZero();
        verify(telegramClient, timeout(3000)).execute(sent("заказ не найден"));

        bot.consume(update("/start r_BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB"));
        assertThat(jdbc.queryForObject("SELECT subject_type FROM tg_subscription", String.class))
                .isEqualTo("RESERVATION");

        bot.consume(update("привет"));
        verify(telegramClient, timeout(3000)).execute(sent("по ссылке со страницы заказа"));
    }

    @Test
    void statusChangeIsSentAfterCommitOnly() throws Exception {
        long id = id(order("ru"));
        bot.consume(update("/start " + token(id)));
        long kese = venueOrderId(id, 1);

        new TransactionTemplate(txManager).executeWithoutResult(tx -> {
            statusService.accept(kese, 12, "15");
            tx.setRollbackOnly();
        });
        verify(telegramClient, after(700).never()).execute(sent("будет готов"));

        statusService.accept(kese, 12, "15");
        verify(telegramClient, timeout(3000)).execute(sent("F-0001: KESE Чайкана — заказ принят, будет готов примерно через 12 мин."));
        statusService.markReady(kese, "15");
        verify(telegramClient, timeout(3000)).execute(sent("Заберите на выдаче"));
    }

    @Test
    void telegramFailureDoesNotBreakStatusChange() throws Exception {
        long id = id(order("ru"));
        bot.consume(update("/start " + token(id)));
        long kese = venueOrderId(id, 1);
        when(telegramClient.execute(any(SendMessage.class))).thenThrow(new TelegramApiException("Telegram недоступен"));

        mvc.perform(post("/api/kitchen/orders/{id}/accept", kese)
                        .header("Authorization", "Bearer " + TestJwt.access("15", "COOK", Map.of("venueId", 1L)))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"etaMinutes\":10}"))
                .andExpect(status().isOk());

        verify(telegramClient, timeout(3000)).execute(sent("будет готов"));
        assertThat(jdbc.queryForObject("SELECT status FROM venue_order WHERE id = ?", String.class, kese))
                .isEqualTo("COOKING");
    }

    @Test
    void subscriptionLimitPerChatAndStop() throws Exception {
        for (int i = 0; i < 20; i++) {
            bot.consume(update("/start r_" + String.format("%032d", i)));
        }
        assertThat(count()).isEqualTo(20);
        bot.consume(update("/start r_" + "9".repeat(32)));
        assertThat(count()).as("21-я подписка не создаётся").isEqualTo(20);
        verify(telegramClient, timeout(3000)).execute(sent("Слишком много подписок"));
        bot.consume(update("/start r_" + String.format("%032d", 0)));
        assertThat(count()).as("повтор существующей не упирается в лимит").isEqualTo(20);

        bot.consume(update("/stop"));
        assertThat(count()).isZero();
        verify(telegramClient, timeout(3000)).execute(sent("отписались от всех"));
    }

    @Test
    void cleanupRemovesOldAndFinishedOrderSubscriptions() throws Exception {
        long finished = id(order("ru"));
        long active = id(order("ru"));
        bot.consume(update("/start " + token(finished)));
        bot.consume(update("/start " + token(active)));
        bot.consume(update("/start r_" + "D".repeat(32)));
        bot.consume(update("/start r_" + "E".repeat(32)));
        jdbc.update("UPDATE orders SET status = 'CANCELLED', created_at = now() - interval '2 days' WHERE id = ?",
                finished);
        jdbc.update("UPDATE tg_subscription SET created_at = now() - interval '31 days' WHERE subject_token = ?",
                "D".repeat(32));

        cleanup.cleanup();

        assertThat(jdbc.queryForList("SELECT subject_token FROM tg_subscription ORDER BY id", String.class))
                .containsExactly(token(active), "E".repeat(32));
    }

    @Test
    void blockedBotRemovesChatSubscriptions() throws Exception {
        bot.consume(update("/start r_" + "F".repeat(32)));
        verify(telegramClient, timeout(3000)).execute(sent("уведомления о брони"));
        TelegramApiRequestException blocked = new TelegramApiRequestException("Forbidden: bot was blocked by the user",
                new org.telegram.telegrambots.meta.api.objects.ApiResponse<>(false, 403,
                        "Forbidden: bot was blocked by the user", null, null));
        when(telegramClient.execute(any(SendMessage.class))).thenThrow(blocked);

        mvc.perform(post("/internal/notify").header(InternalKeyFilter.HEADER, INTERNAL_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reservationToken\":\"%s\",\"event\":\"REMINDER\",\"lang\":\"ru\"}"
                                .formatted("F".repeat(32))))
                .andExpect(status().isAccepted());

        long deadline = System.currentTimeMillis() + 3000;
        while (count() > 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        assertThat(count()).as("403 — подписки чата удалены").isZero();
    }

    @Test
    void telegramLinkForOrder() throws Exception {
        String token = token(order("ru"));
        mvc.perform(get("/api/orders/{token}/telegram-link", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("https://t.me/foodcity_test_bot?start=" + token));
        mvc.perform(get("/api/orders/{token}/telegram-link", "A".repeat(32))).andExpect(status().isNotFound());
    }

    @Test
    void internalNotifySendsReservationMessages() throws Exception {
        String reservation = "C".repeat(32);
        bot.consume(update("/start r_" + reservation));
        String body = "{\"reservationToken\":\"%s\",\"event\":\"CONFIRMED\",\"lang\":\"kg\"}".formatted(reservation);

        mvc.perform(post("/internal/notify").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/internal/notify").header(InternalKeyFilter.HEADER, INTERNAL_KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted());
        verify(telegramClient, timeout(3000)).execute(sent("Брондооңуз ырасталды"));
        // повтор того же события от core (ретрай) — 202, но второго сообщения нет
        mvc.perform(post("/internal/notify").header(InternalKeyFilter.HEADER, INTERNAL_KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted());
        verify(telegramClient, after(700).times(1)).execute(sent("Брондооңуз ырасталды"));

        mvc.perform(post("/internal/notify").header(InternalKeyFilter.HEADER, INTERNAL_KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"event\":\"CONFIRMED\",\"lang\":\"ru\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void boardShowsPreparingAndReadyWithoutPersonalData() throws Exception {
        long first = id(order("ru"));
        long second = id(order("ru"));
        long kese = venueOrderId(first, 1);
        statusService.accept(kese, 10, "15");
        statusService.markReady(kese, "15");
        mvc.perform(post("/api/cashier/orders/{id}/cancel", second).header("Authorization", "Bearer " + CASHIER)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"передумал\"}")).andExpect(status().isOk());

        String board = mvc.perform(get("/api/board"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ready", hasSize(1)))
                .andExpect(jsonPath("$.ready[0].orderNumber").value("F-0001"))
                .andExpect(jsonPath("$.ready[0].venueId").value(1))
                .andExpect(jsonPath("$.ready[0].venueName.ru").value("KESE Чайкана"))
                .andExpect(jsonPath("$.preparing", hasSize(1)))
                .andExpect(jsonPath("$.preparing[0].venueId").value(2))
                .andReturn().getResponse().getContentAsString();
        assertThat(board).doesNotContain("Айгуль", "+996");

        // кэш 2 с сбрасывается изменением: сразу после «выдано» табло уже без F-0001
        mvc.perform(post("/api/cashier/orders/{id}/mark-paid", first).header("Authorization", "Bearer " + CASHIER))
                .andExpect(status().isOk());
        statusService.handOver(kese, "15");
        mvc.perform(get("/api/board")).andExpect(jsonPath("$.ready", hasSize(0)));
    }

    private ResultActions order(String lang) throws Exception {
        return mvc.perform(post("/api/cashier/orders").header("Authorization", "Bearer " + CASHIER).header("Idempotency-Key", UUID.randomUUID().toString())
                .header("Accept-Language", lang).contentType(MediaType.APPLICATION_JSON)
                .content(CreateOrderApiTest.body("PICKUP", "CASH", "+99655580" + String.format("%04d", seq++), "")));
    }

    private int seq;

    private static long id(ResultActions created) throws Exception {
        return ((Integer) JsonPath.read(created.andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString(), "$.id")).longValue();
    }

    private String token(ResultActions created) throws Exception {
        return token(id(created));
    }

    private String token(long orderId) {
        return jdbc.queryForObject("SELECT public_token FROM orders WHERE id = ?", String.class, orderId);
    }

    private long venueOrderId(long orderId, long venueId) {
        return jdbc.queryForObject("SELECT id FROM venue_order WHERE order_id = ? AND venue_id = ?", Long.class,
                orderId, venueId);
    }

    private int count() {
        return jdbc.queryForObject("SELECT count(*) FROM tg_subscription", Integer.class);
    }

    private static SendMessage sent(String fragment) {
        return argThat(m -> m != null && m.getChatId().equals(String.valueOf(CHAT)) && m.getText().contains(fragment));
    }

    /** Текст и инлайн-кнопка со ссылкой на страницу заказа. */
    private static SendMessage sentWithButton(String fragment, String url) {
        return argThat(m -> m != null && m.getChatId().equals(String.valueOf(CHAT)) && m.getText().contains(fragment)
                && m.getReplyMarkup() instanceof InlineKeyboardMarkup keyboard && keyboard.getKeyboard().stream()
                        .flatMap(java.util.Collection::stream).anyMatch(button -> url.equals(button.getUrl())));
    }

    private static Update update(String text) {
        Chat chat = new Chat(CHAT, "private");
        User from = new User(CHAT, "Гость", false);
        from.setLanguageCode("ru");
        Message message = new Message();
        message.setChat(chat);
        message.setFrom(from);
        message.setText(text);
        Update update = new Update();
        update.setMessage(message);
        return update;
    }
}
