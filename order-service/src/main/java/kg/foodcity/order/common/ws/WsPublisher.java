package kg.foodcity.order.common.ws;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Отправляет {@link WsEvent} в брокер после коммита (ТЗ §12, architecture.md §5): гость и кухня не увидят статус,
 * которого нет в БД. Брокер в памяти, отправка быстрая, поэтому без {@code @Async}. Ошибка отправки только
 * пишется в лог: статус уже сохранён, а исключение после коммита превратило бы успешный ответ в 500.
 */
@Component
public class WsPublisher {

    private static final Logger log = LoggerFactory.getLogger(WsPublisher.class);

    /** Личная очередь; клиент подписывается на {@code /user/queue/notifications}. */
    public static final String USER_QUEUE = "/queue/notifications";

    private final SimpMessagingTemplate template;

    public WsPublisher(SimpMessagingTemplate template) {
        this.template = template;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void send(WsEvent event) {
        try {
            template.convertAndSend(event.destination(), event.payload());
        } catch (RuntimeException e) {
            log.error("WebSocket: не удалось отправить в {}", event.destination(), e);
        }
    }

    /** Личная очередь: брокер доставит только в сессии, где Principal = {@code event.user()}. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void sendToUser(UserWsEvent event) {
        try {
            template.convertAndSendToUser(event.user(), USER_QUEUE, event.payload());
        } catch (RuntimeException e) {
            log.error("WebSocket: не удалось отправить пользователю {}", event.user(), e);
        }
    }
}
