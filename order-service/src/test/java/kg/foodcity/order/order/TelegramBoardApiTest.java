package kg.foodcity.order.order;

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

    @BeforeEach
    void coreAnswers() {
        when(coreClient.quote(any())).thenReturn(response(List.of(plov(0), pizza(1)), null));
    }

    @Test
    void botIsOffWithoutToken() {
        assertThat(context.getBeanNamesForType(TelegramBotsLongPollingApplication.class)).isEmpty();
        // без клиента Bot API отправка молча пропускается
        TelegramSender sender = new TelegramSender(new StaticListableBeanFactory().getBeanProvider(TelegramClient.class));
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
    }

    private ResultActions order(String lang) throws Exception {
        return mvc.perform(post("/api/cashier/orders").header("Authorization", "Bearer " + CASHIER)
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
