package kg.foodcity.order.order;

import static kg.foodcity.order.order.CoreFixtures.TABLE_TOKEN;
import static kg.foodcity.order.order.CoreFixtures.plov;
import static kg.foodcity.order.order.CoreFixtures.pizza;
import static kg.foodcity.order.order.CoreFixtures.response;
import static kg.foodcity.order.order.CoreFixtures.table;
import static kg.foodcity.order.order.CoreFixtures.teaWithHoney;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import kg.foodcity.order.common.error.BadRequestException;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import kg.foodcity.order.order.client.CoreClient;
import kg.foodcity.order.order.client.InternalQuoteRequest;
import kg.foodcity.order.order.client.InternalQuoteResponse;
import kg.foodcity.order.order.dto.CartItem;
import kg.foodcity.order.order.dto.DeliveryAddress;
import kg.foodcity.order.order.dto.QuoteRequest;
import kg.foodcity.order.promo.PromoService;
import kg.foodcity.order.setting.SettingKey;
import kg.foodcity.order.setting.SettingService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Правила расчёта корзины ТЗ §6.3 (+ доставка §6.5) без Spring: core и настройки подменены. */
class QuoteServiceTest {

    /** 2026-12-21 13:05 по Бишкеку. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-21T07:05:00Z"), ZoneId.of("Asia/Bishkek"));

    private final CoreClient core = mock(CoreClient.class);
    private final SettingService settings = mock(SettingService.class);
    private final PromoService promos = mock(PromoService.class);
    private final kg.foodcity.order.loyalty.LoyaltyService loyalty =
            org.mockito.Mockito.mock(kg.foodcity.order.loyalty.LoyaltyService.class);
    private final QuoteService service = new QuoteService(core, settings, CLOCK, promos, loyalty);

    @Test
    void cartIsSplitByVenueInCartOrderAndMoneyIsSummedOnServer() {
        coreReturns(response(List.of(pizza(0), plov(1), teaWithHoney(2), plov(3)), table(1)));

        QuoteResult quote = service.quote(dineIn(cart(2), cart(1), cart(1), cart(1)));

        assertThat(quote.venues()).extracting(QuoteResult.VenueQuote::venueId).containsExactly(2L, 1L, 3L);
        QuoteResult.VenueQuote pizzaVenue = quote.venues().getFirst();
        assertThat(pizzaVenue.items().getFirst().getLineTotal()).isEqualTo(new BigDecimal("1180.00"));
        assertThat(pizzaVenue.prepMinutes()).isEqualTo(15);
        assertThat(quote.venues().get(1).items()).hasSize(2);
        assertThat(quote.venues().get(1).subtotal()).isEqualTo(new BigDecimal("700.00"));
        assertThat(quote.subtotal()).isEqualTo(new BigDecimal("2070.00"));
        assertThat(quote.deliveryFee()).isEqualTo(new BigDecimal("0.00"));
        assertThat(quote.total()).isEqualTo(new BigDecimal("2070.00"));
        assertThat(quote.errors()).isEmpty();
    }

    @Test
    void snapshotKeepsBothLanguagesAndModifiers() {
        coreReturns(response(List.of(teaWithHoney(0)), table(1)));

        OrderItem tea = service.quote(dineIn(cart(1))).venues().getFirst().items().getFirst();

        assertThat(tea.getNameKg()).isEqualTo("Пайдалуу чайы");
        assertThat(tea.getNameRu()).isEqualTo("Чай «Пайдалуу»");
        assertThat(tea.getMods()).singleElement().satisfies(mod -> {
            assertThat(mod.getOptionNameKg()).isEqualTo("Бал");
            assertThat(mod.getOptionNameRu()).isEqualTo("Мёд");
            assertThat(mod.getPriceDelta()).isEqualTo(new BigDecimal("70.00"));
        });
    }

    @Test
    void moneyIsRoundedHalfUp() {
        coreReturns(response(List.of(CoreFixtures.item(0, 1, 1, "a", "a", Station.HOT, "33.335", 5)), table(1)));

        OrderItem item = service.quote(dineIn(cart(3))).venues().getFirst().items().getFirst();

        assertThat(item.getUnitPrice()).isEqualTo(new BigDecimal("33.34"));
        assertThat(item.getLineTotal()).isEqualTo(new BigDecimal("100.02"));
    }

    @Test
    void drinksGoToBarOfTableFloorAndTakeawayToFirstFloorBar() {
        coreReturns(response(List.of(teaWithHoney(0)), table(2)));
        assertThat(service.quote(dineIn(cart(1))).venues().getFirst().items().getFirst().getStation())
                .isEqualTo(Station.BAR_2);

        coreReturns(response(List.of(teaWithHoney(0)), null));
        assertThat(service.quote(request(OrderType.PICKUP, null, null, null, cart(1)))
                .venues().getFirst().items().getFirst().getStation()).isEqualTo(Station.BAR_1);

        assertThat(QuoteService.barOf(OrderType.DINE_IN, table(3))).isEqualTo(Station.BAR_3);
        assertThat(QuoteService.barOf(OrderType.DELIVERY, table(3))).isEqualTo(Station.BAR_1);
        assertThatThrownBy(() -> QuoteService.barOf(OrderType.DINE_IN, table(4)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void eachTypeRequiresItsField() {
        assertMissing(request(OrderType.DINE_IN, null, null, null, cart(1)), "tableQrToken");
        assertMissing(request(OrderType.PREORDER, null, null, null, cart(1)), "scheduledAt");
        assertMissing(request(OrderType.DELIVERY, null, null, null, cart(1)), "delivery");
        verifyNoInteractions(core);
    }

    @Test
    void tableTokenGoesToCoreOnlyForDineIn() {
        coreReturns(response(List.of(plov(0)), null));

        service.quote(request(OrderType.PICKUP, TABLE_TOKEN, null, null, cart(1)));

        assertThat(sentToCore().tableQrToken()).isNull();
        assertThat(sentToCore().at()).isEqualTo(OffsetDateTime.now(CLOCK));
    }

    @Test
    void preorderIsCheckedAtItsTimeAndMustBeInFuture() {
        OffsetDateTime evening = OffsetDateTime.parse("2026-12-21T19:00:00+06:00");
        coreReturns(response(List.of(plov(0)), null));

        assertThat(service.quote(request(OrderType.PREORDER, null, evening, null, cart(1))).errors()).isEmpty();
        assertThat(sentToCore().at()).isEqualTo(evening);

        OffsetDateTime morning = OffsetDateTime.parse("2026-12-21T09:00:00+06:00");
        assertThat(service.quote(request(OrderType.PREORDER, null, morning, null, cart(1))).errors())
                .extracting(FieldError::field).containsExactly("scheduledAt");
    }

    @Test
    void coreErrorsArePassedAndClosedVenueItemsAreNotCharged() {
        InternalQuoteResponse withClosedPizza = new InternalQuoteResponse(List.of(plov(0), pizza(1)),
                List.of(CoreFixtures.venue(1, true), CoreFixtures.venue(2, false)), table(1),
                List.of(new FieldError("items[2]", "Блюдо в стоп-листе")));
        coreReturns(withClosedPizza);

        QuoteResult quote = service.quote(dineIn(cart(1), cart(1), cart(1)));

        assertThat(quote.errors()).extracting(FieldError::field).containsExactlyInAnyOrder("items[2]", "items[1]");
        assertThat(quote.errors()).extracting(FieldError::message).contains("Точка сейчас закрыта");
        assertThat(quote.total()).isEqualTo(new BigDecimal("350.00"));
    }

    @Test
    void closedVenueErrorIsNotDuplicatedWhenCoreAlreadyReportedIt() {
        coreReturns(new InternalQuoteResponse(List.of(pizza(0)), List.of(CoreFixtures.venue(2, false)), null,
                List.of(new FieldError("items[0]", "Tez Tez закрыт"))));

        assertThat(service.quote(request(OrderType.PICKUP, null, null, null, cart(1))).errors()).hasSize(1);
    }

    @Test
    void unknownTableIsAnError() {
        coreReturns(response(List.of(plov(0)), null));

        assertThat(service.quote(dineIn(cart(1))).errors()).extracting(FieldError::field)
                .containsExactly("tableQrToken");
    }

    @Test
    void deliveryFeeAndLimitsComeFromSettings() {
        deliverySettings(true);
        coreReturns(response(List.of(plov(0)), null));
        QuoteResult cheap = service.quote(delivery(cart(1)));
        assertThat(cheap.deliveryFee()).isEqualTo(new BigDecimal("150.00"));
        assertThat(cheap.total()).isEqualTo(new BigDecimal("500.00"));
        assertThat(cheap.errors()).isEmpty();

        QuoteResult big = service.quote(delivery(cart(6)));
        assertThat(big.deliveryFee()).isEqualTo(new BigDecimal("0.00"));

        coreReturns(response(List.of(CoreFixtures.item(0, 1, 1, "a", "a", Station.HOT, "100.00", 5)), null));
        assertThat(service.quote(delivery(cart(1))).errors()).extracting(FieldError::field)
                .containsExactly("subtotal");
    }

    @Test
    void disabledDeliveryIsAnError() {
        deliverySettings(false);
        coreReturns(response(List.of(plov(0), plov(1)), null));

        assertThat(service.quote(delivery(cart(1), cart(1))).errors()).extracting(FieldError::field)
                .containsExactly("type");
    }

    @Test
    void acceptedPromoGoesToDiscountAndTotal() {
        coreReturns(response(List.of(plov(0)), null));
        when(promos.check(any(), any(), any(), any(), any(), any())).thenReturn(new PromoService.Check(
                new PromoService.Applied(5L, "NEWYEAR", new BigDecimal("35.00")), null));

        QuoteResult quote = service.quote(new QuoteRequest(OrderType.PICKUP, null, null, null, null,
                List.of(cart(1)), "newyear", null));

        assertThat(quote.errors()).isEmpty();
        assertThat(quote.discount()).isEqualTo(new BigDecimal("35.00"));
        assertThat(quote.total()).isEqualTo(new BigDecimal("315.00"));
        assertThat(quote.promo().promoId()).isEqualTo(5L);
    }

    @Test
    void rejectedPromoIsFieldErrorAndPointsAreNotAcceptedYet() {
        coreReturns(response(List.of(plov(0)), null));
        when(promos.check(any(), any(), any(), any(), any(), any()))
                .thenReturn(new PromoService.Check(null, new FieldError("promoCode", "Промокод не найден")));
        QuoteRequest request = new QuoteRequest(OrderType.PICKUP, null, null, null, null, List.of(cart(1)),
                "NEWYEAR", new BigDecimal("10.00"));
        // гость: баллы не принимаются (правила баллов — LoyaltyApiTest)
        when(loyalty.check(any(), any(), any())).thenReturn(new kg.foodcity.order.loyalty.LoyaltyService.Check(null,
                new FieldError("pointsToUse", "Баллы доступны после входа в аккаунт")));

        QuoteResult quote = service.quote(request);

        assertThat(quote.errors()).extracting(FieldError::field).containsExactly("promoCode", "pointsToUse");
        assertThat(quote.discount()).isEqualTo(new BigDecimal("0.00"));
        assertThat(quote.total()).isEqualTo(new BigDecimal("350.00"));
        assertThat(quote.promo()).isNull();
    }

    private void deliverySettings(boolean enabled) {
        when(settings.getBoolean(SettingKey.DELIVERY_ENABLED)).thenReturn(enabled);
        when(settings.getMoney(SettingKey.DELIVERY_FEE)).thenReturn(new BigDecimal("150.00"));
        when(settings.getMoney(SettingKey.DELIVERY_FREE_FROM)).thenReturn(new BigDecimal("2000.00"));
        when(settings.getMoney(SettingKey.DELIVERY_MIN_TOTAL)).thenReturn(new BigDecimal("300.00"));
    }

    private void assertMissing(QuoteRequest request, String field) {
        assertThatThrownBy(() -> service.quote(request))
                .isInstanceOfSatisfying(BadRequestException.class, e ->
                        assertThat(e.getErrors()).extracting(FieldError::field).containsExactly(field));
    }

    private void coreReturns(InternalQuoteResponse response) {
        when(core.quote(any())).thenReturn(response);
    }

    private InternalQuoteRequest sentToCore() {
        ArgumentCaptor<InternalQuoteRequest> captor = ArgumentCaptor.forClass(InternalQuoteRequest.class);
        verify(core, org.mockito.Mockito.atLeastOnce()).quote(captor.capture());
        return captor.getValue();
    }

    static CartItem cart(int qty) {
        return new CartItem(1L, qty, List.of(), null);
    }

    private static QuoteRequest dineIn(CartItem... items) {
        return request(OrderType.DINE_IN, TABLE_TOKEN, null, null, items);
    }

    private static QuoteRequest delivery(CartItem... items) {
        return request(OrderType.DELIVERY, null, null,
                new DeliveryAddress("Чуй 100", null, null, null, null, null), items);
    }

    private static QuoteRequest request(OrderType type, String table, OffsetDateTime at, DeliveryAddress address,
            CartItem... items) {
        return new QuoteRequest(type, table, true, at, address, List.of(items), null, null);
    }
}
