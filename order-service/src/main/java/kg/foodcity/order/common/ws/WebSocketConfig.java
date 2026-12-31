package kg.foodcity.order.common.ws;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * STOMP на {@code /ws} (снаружи {@code /order/ws}, ТЗ §11, architecture.md §5). Брокер в памяти на {@code /topic} и {@code /queue} (личная очередь {@code /user/queue/notifications}, ЛР 8):
 * сервер один, внешний брокер не нужен. Клиенты только подписываются; кто на что может подписаться — в
 * {@link StompAuthInterceptor}, отправка сообщений — через {@link WsEvent} после коммита.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final StompAuthInterceptor stompAuthInterceptor;

    public WebSocketConfig(StompAuthInterceptor stompAuthInterceptor) {
        this.stompAuthInterceptor = stompAuthInterceptor;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // JWT приходит в кадре CONNECT, а не в cookie: чужой сайт не подключится от имени сотрудника, Origin любой
        registry.addEndpoint("/ws").setAllowedOriginPatterns("*");
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // /queue — только для личных очередей /user/queue/... : прямую подписку на /queue запрещает StompAuthInterceptor
        registry.enableSimpleBroker("/topic", "/queue");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(stompAuthInterceptor);
    }
}
