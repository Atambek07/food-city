package kg.foodcity.order.common.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Правила подписки на топики и вход по JWT в CONNECT без поднятия сервера. */
class StompAuthInterceptorTest {

    /** Платёж 7 принадлежит заказу с токеном «good» (AT-06). */
    private static final PaymentTopicAccess PAYMENTS = (id, token) -> id == 7 && "good".equals(token);

    private final JwtDecoder decoder = mock(JwtDecoder.class);
    private final StompAuthInterceptor interceptor =
            new StompAuthInterceptor(decoder, rolesConverter(), Clock.systemUTC(), PAYMENTS);

    @Test
    void paymentTopicNeedsOrderToken() {
        assertThatCode(() -> interceptor.checkSubscribe("/topic/payments/7", null, "good")).doesNotThrowAnyException();
        assertThatThrownBy(() -> interceptor.checkSubscribe("/topic/payments/7", null))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> interceptor.checkSubscribe("/topic/payments/7", null, "bad"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> interceptor.checkSubscribe("/topic/payments/8", null, "good"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> interceptor.checkSubscribe("/topic/payments/*", null, "good"))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void guestTopicsAreOpenByToken() {
        assertThatCode(() -> interceptor.checkSubscribe("/topic/orders/q7Hn2VdP0xLm4KsR9tYb6WcE1uZa8FgJ", null))
                .doesNotThrowAnyException();
        assertThatCode(() -> interceptor.checkSubscribe("/topic/board", null)).doesNotThrowAnyException();
    }

    @Test
    void kitchenTopicOnlyForStaffOfThatVenue() {
        assertThatCode(() -> interceptor.checkSubscribe("/topic/kitchen/2", staff("COOK", "venueId", 2)))
                .doesNotThrowAnyException();
        assertThatCode(() -> interceptor.checkSubscribe("/topic/kitchen/2", staff("VENUE_MANAGER", "venueId", 2)))
                .doesNotThrowAnyException();
        assertDenied("/topic/kitchen/1", staff("COOK", "venueId", 2));
        assertDenied("/topic/kitchen/2", staff("CASHIER", "venueId", 2));
        assertDenied("/topic/kitchen/2", staff("COOK", "hallId", 2));
        assertDenied("/topic/kitchen/2", null);
    }

    @Test
    void staffChatAndPersonalTopics() {
        var waiter = staff("WAITER", "hallId", 1);
        assertThatCode(() -> interceptor.checkSubscribe("/topic/staff-chat", staff("COOK", "venueId", 2)))
                .doesNotThrowAnyException();
        assertThatCode(() -> interceptor.checkSubscribe("/topic/staff/15", waiter)).doesNotThrowAnyException();
        assertThatCode(() -> interceptor.checkSubscribe("/topic/staff-hall/1", waiter)).doesNotThrowAnyException();
        assertDenied("/topic/staff-hall/2", waiter);
        assertDenied("/topic/staff/16", waiter);
        assertDenied("/topic/staff/*", waiter);
        assertDenied("/topic/staff-chat", null);
    }

    @Test
    void waiterAndCashierTopicsByRole() {
        assertThatCode(() -> interceptor.checkSubscribe("/topic/waiter/1", staff("WAITER", "hallId", 1)))
                .doesNotThrowAnyException();
        assertDenied("/topic/waiter/2", staff("WAITER", "hallId", 1));
        assertThatCode(() -> interceptor.checkSubscribe("/topic/cashier", staff("ADMIN", "x", 0)))
                .doesNotThrowAnyException();
        assertDenied("/topic/cashier", staff("COOK", "venueId", 1));
    }

    @Test
    void staffPersonalTopicOnlyOwnIdAndHallTopicByHall() {
        // subject в тестовом токене — 15
        assertThatCode(() -> interceptor.checkSubscribe("/topic/staff/15", staff("WAITER", "hallId", 1)))
                .doesNotThrowAnyException();
        assertThatCode(() -> interceptor.checkSubscribe("/topic/staff/15", staff("COOK", "venueId", 1)))
                .doesNotThrowAnyException();
        assertDenied("/topic/staff/16", staff("WAITER", "hallId", 1));
        assertDenied("/topic/staff/015", staff("WAITER", "hallId", 1));
        assertDenied("/topic/staff/15", null);
        assertDenied("/topic/staff/*", staff("ADMIN", "x", 0));
        assertThatCode(() -> interceptor.checkSubscribe("/topic/staff-hall/1", staff("WAITER", "hallId", 1)))
                .doesNotThrowAnyException();
        assertDenied("/topic/staff-hall/2", staff("WAITER", "hallId", 1));
        assertDenied("/topic/staff-hall/1", staff("CUSTOMER", "hallId", 1));
    }

    @Test
    void adminTopicOnlyForAdmin() {
        assertThatCode(() -> interceptor.checkSubscribe("/topic/admin", staff("ADMIN", "x", 0))).doesNotThrowAnyException();
        assertThatCode(() -> interceptor.checkSubscribe("/topic/admin", staff("FLOOR_ADMIN", "hallId", 1)))
                .doesNotThrowAnyException();
        assertDenied("/topic/admin", staff("WAITER", "hallId", 1));
        assertDenied("/topic/admin", null);
    }

    @Test
    void patternsUnknownTopicsAndPaymentsAreDenied() {
        // брокер понимает шаблоны: такая подписка получила бы сообщения всех точек и всех заказов
        assertDenied("/topic/kitchen/*", staff("COOK", "venueId", 1));
        assertDenied("/topic/orders/*", null);
        assertDenied("/topic/orders/**", null);
        assertDenied("/topic/**", staff("ADMIN", "x", 0));
        assertDenied("/topic/orders/abc/def", null);
        assertDenied("/topic/payments/5", null);
        // ведущий ноль — другой адрес брокера: не должен считаться топиком точки 1
        assertDenied("/topic/kitchen/01", staff("COOK", "venueId", 1));
        assertDenied(null, null);
    }

    @Test
    void connectWithValidTokenSetsUser() {
        Jwt jwt = jwt("COOK", "venueId", 2);
        when(decoder.decode("good")).thenReturn(jwt);
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", "Bearer good");
        accessor.setLeaveMutable(true);

        interceptor.preSend(MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders()), null);

        assertThat(accessor.getUser()).isInstanceOf(JwtAuthenticationToken.class);
    }

    @Test
    void connectWithBadTokenIsRejectedAndWithoutTokenIsGuest() {
        when(decoder.decode("bad")).thenThrow(new BadJwtException("подпись"));

        assertThatThrownBy(() -> interceptor.preSend(connect("Bearer bad"), null)).isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> interceptor.preSend(connect("Basic abc"), null))
                .isInstanceOf(BadCredentialsException.class);
        assertThatCode(() -> interceptor.preSend(connect(null), null)).doesNotThrowAnyException();
    }

    @Test
    void expiredTokenCannotSubscribeToStaffTopicsButGuestTopicsStayOpen() {
        // сессия открыта в 12:00 с токеном до 12:15, подписка — в 12:20
        Instant connectedAt = Instant.parse("2026-12-23T06:00:00Z");
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "HS256").subject("15").claim("role", "COOK")
                .claim("venueId", 1L).issuedAt(connectedAt).expiresAt(connectedAt.plusSeconds(900)).build();
        var cook = new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_COOK")));
        var later = new StompAuthInterceptor(decoder, rolesConverter(),
                Clock.fixed(connectedAt.plusSeconds(1200), ZoneOffset.UTC), PAYMENTS);

        assertThatThrownBy(() -> later.checkSubscribe("/topic/kitchen/1", cook))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("истёк");
        assertThatCode(() -> later.checkSubscribe("/topic/orders/abc", cook)).doesNotThrowAnyException();
    }

    @Test
    void subscribeWithoutConnectIsDenied() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/kitchen/1");
        Message<byte[]> subscribe = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(subscribe, null)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void clientCannotSend() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setDestination("/topic/orders/abc");
        Message<byte[]> send = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(send, null)).isInstanceOf(AccessDeniedException.class);
    }

    private void assertDenied(String destination, Principal user) {
        assertThatThrownBy(() -> interceptor.checkSubscribe(destination, user))
                .isInstanceOf(AccessDeniedException.class);
    }

    private static Message<byte[]> connect(String authorization) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        if (authorization != null) {
            accessor.addNativeHeader("Authorization", authorization);
        }
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private static JwtAuthenticationToken staff(String role, String claim, long value) {
        return new JwtAuthenticationToken(jwt(role, claim, value), List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private static Jwt jwt(String role, String claim, long value) {
        return Jwt.withTokenValue("t").header("alg", "HS256").subject("15").claim("role", role)
                .claim(claim, value).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
    }

    private static JwtAuthenticationConverter rolesConverter() {
        var roles = new org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("role");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }
}
