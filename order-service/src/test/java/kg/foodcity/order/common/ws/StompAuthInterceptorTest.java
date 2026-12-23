package kg.foodcity.order.common.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.security.Principal;
import java.time.Instant;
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

    private final JwtDecoder decoder = mock(JwtDecoder.class);
    private final StompAuthInterceptor interceptor = new StompAuthInterceptor(decoder, rolesConverter());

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
    void waiterAndCashierTopicsByRole() {
        assertThatCode(() -> interceptor.checkSubscribe("/topic/waiter/1", staff("WAITER", "hallId", 1)))
                .doesNotThrowAnyException();
        assertDenied("/topic/waiter/2", staff("WAITER", "hallId", 1));
        assertThatCode(() -> interceptor.checkSubscribe("/topic/cashier", staff("ADMIN", "x", 0)))
                .doesNotThrowAnyException();
        assertDenied("/topic/cashier", staff("COOK", "venueId", 1));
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
