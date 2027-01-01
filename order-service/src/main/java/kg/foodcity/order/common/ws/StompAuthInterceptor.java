package kg.foodcity.order.common.ws;

import java.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Доступ к STOMP (решение AT-00 №28). {@code CONNECT}: заголовок {@code Authorization: Bearer <JWT>} проверяется тем
 * же {@link JwtDecoder}, что и REST; без заголовка — гость, с плохим токеном соединение отклоняется.
 * {@code SUBSCRIBE}: топики персонала — по роли и владению (точка, зал из токена), гостевые — по секретному токену.
 * Неизвестный топик и {@code SEND} от клиента запрещены: иначе гость разослал бы поддельный статус в чужой топик.
 * <p>
 * Пути сверяются целиком: брокер понимает шаблоны, и подписка на {@code /topic/kitchen/*} иначе получила бы все точки.
 */
@Component
public class StompAuthInterceptor implements ChannelInterceptor {

    private static final Pattern ORDER = Pattern.compile("/topic/orders/[A-Za-z0-9_-]+");
    // id без ведущих нулей: /topic/kitchen/01 — другой адрес брокера, сообщения точки 1 туда не придут
    private static final Pattern KITCHEN = Pattern.compile("/topic/kitchen/([1-9]\\d{0,17})");
    private static final Pattern WAITER = Pattern.compile("/topic/waiter/([1-9]\\d{0,17})");
    private static final Pattern STAFF = Pattern.compile("/topic/staff/([1-9]\\d{0,17})");
    private static final Pattern STAFF_HALL = Pattern.compile("/topic/staff-hall/([1-9]\\d{0,17})");
    private static final Pattern PAYMENT = Pattern.compile("/topic/payments/([1-9]\\d{0,17})");

    /** Заголовок SUBSCRIBE с секретным токеном заказа для {@code /topic/payments/{id}} (решение AT-03 №13). */
    public static final String TOKEN_HEADER = "token";

    private final JwtDecoder jwtDecoder;
    private final JwtAuthenticationConverter authenticationConverter;
    private final Clock clock;
    private final PaymentTopicAccess paymentAccess;

    public StompAuthInterceptor(JwtDecoder jwtDecoder, JwtAuthenticationConverter authenticationConverter,
            Clock clock, PaymentTopicAccess paymentAccess) {
        this.jwtDecoder = jwtDecoder;
        this.authenticationConverter = authenticationConverter;
        this.clock = clock;
        this.paymentAccess = paymentAccess;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        if (command == StompCommand.CONNECT || command == StompCommand.STOMP) {
            authenticate(accessor);
        } else if (command == StompCommand.SUBSCRIBE) {
            checkSubscribe(accessor.getDestination(), accessor.getUser(), accessor.getFirstNativeHeader(TOKEN_HEADER));
        } else if (command == StompCommand.SEND) {
            throw new AccessDeniedException("Клиент не отправляет сообщения, только подписывается");
        }
        return message;
    }

    private void authenticate(StompHeaderAccessor accessor) {
        String header = accessor.getFirstNativeHeader("Authorization");
        if (header == null) {
            return;
        }
        if (!header.startsWith("Bearer ")) {
            throw new BadCredentialsException("Ожидается Authorization: Bearer <токен>");
        }
        Jwt jwt = jwtDecoder.decode(header.substring("Bearer ".length()));
        accessor.setUser(authenticationConverter.convert(jwt));
    }

    void checkSubscribe(String destination, Principal user) {
        checkSubscribe(destination, user, null);
    }

    /**
     * Правила топиков ТЗ §11. {@code /topic/payments/{id}} — только с заголовком {@code token} = publicToken заказа
     * этого платежа (решение AT-03 №13): id платежа последовательный, без токена чужие платежи перебирались бы.
     */
    void checkSubscribe(String destination, Principal user, String token) {
        if (destination == null) {
            throw new AccessDeniedException("Не указан топик");
        }
        if (ORDER.matcher(destination).matches() || destination.equals("/topic/board")) {
            return;
        }
        Matcher kitchen = KITCHEN.matcher(destination);
        if (kitchen.matches()) {
            requireClaim(staff(user, "COOK", "VENUE_MANAGER"), "venueId", kitchen.group(1));
            return;
        }
        Matcher waiter = WAITER.matcher(destination);
        if (waiter.matches()) {
            requireClaim(staff(user, "WAITER"), "hallId", waiter.group(1));
            return;
        }
        // R5b: общий чат смены — всем сотрудникам на смене
        if (destination.equals("/topic/staff-chat")) {
            staff(user, "WAITER", "CASHIER", "COOK", "VENUE_MANAGER");
            return;
        }
        // R5a: личный топик сотрудника — только его собственный id; топик зала — по claim hallId
        Matcher personal = STAFF.matcher(destination);
        if (personal.matches()) {
            Jwt jwt = staff(user, "WAITER", "CASHIER", "COOK", "VENUE_MANAGER", "ADMIN", "FLOOR_ADMIN");
            if (!personal.group(1).equals(jwt.getSubject())) {
                throw new AccessDeniedException("Это личный топик другого сотрудника");
            }
            return;
        }
        Matcher hall = STAFF_HALL.matcher(destination);
        if (hall.matches()) {
            requireClaim(staff(user, "WAITER", "CASHIER", "COOK", "VENUE_MANAGER"), "hallId", hall.group(1));
            return;
        }
        Matcher payment = PAYMENT.matcher(destination);
        if (payment.matches()) {
            if (token == null || !paymentAccess.canSubscribe(Long.parseLong(payment.group(1)), token)) {
                throw new AccessDeniedException("Нужен token заказа этого платежа");
            }
            return;
        }
        // R6: «Зал» администратора — вызовы администратора и поручения
        if (destination.equals("/topic/admin")) {
            // в событиях только id и статус — подробности админ этажа получает по API со своим залом
            staff(user, "ADMIN", "FLOOR_ADMIN");
            return;
        }
        // ЛР 8: личная очередь клиента; брокер сам отдаёт в неё только сообщения для Principal этой сессии
        if (destination.equals("/user/queue/notifications")) {
            staff(user, "CUSTOMER");
            return;
        }
        if (destination.equals("/topic/cashier")) {
            staff(user, "CASHIER", "ADMIN");
            return;
        }
        throw new AccessDeniedException("Нет такого топика: " + destination);
    }

    /**
     * Токен из CONNECT хранится в сессии вместе с {@code exp} и сверяется при каждой подписке на топик персонала:
     * сессия живёт дольше access-токена. Уже открытые подписки живут до разрыва соединения, клиент переподключается
     * с новым токеном (решение оркестратора по ревью AT-05).
     */
    private Jwt staff(Principal user, String... roles) {
        if (!(user instanceof JwtAuthenticationToken token)) {
            throw new AccessDeniedException("Нужен вход сотрудника");
        }
        Instant expiresAt = token.getToken().getExpiresAt();
        if (expiresAt == null || !expiresAt.isAfter(Instant.now(clock))) {
            throw new AccessDeniedException("Токен истёк: переподключитесь с новым");
        }
        boolean allowed = token.getAuthorities().stream()
                .anyMatch(a -> Arrays.stream(roles).anyMatch(r -> a.getAuthority().equals("ROLE_" + r)));
        if (!allowed) {
            throw new AccessDeniedException("Топик не для этой роли");
        }
        return token.getToken();
    }

    private static void requireClaim(Jwt jwt, String claim, String expected) {
        Object value = jwt.getClaim(claim);
        if (!(value instanceof Number number) || !String.valueOf(number.longValue()).equals(expected)) {
            throw new AccessDeniedException("Это топик другой точки или зала");
        }
    }
}
