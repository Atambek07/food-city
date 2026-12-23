package kg.foodcity.order.board;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code /topic/board} (AT-11): табло целиком, прочитанное уже после коммита. Снимок, собранный до коммита, при
 * параллельных коммитах мог бы оказаться старым и перезаписать на ТВ более новый. Чтение и отправка под одной
 * блокировкой: кто отправляет позже, тот и прочитал позже — ТВ не откатится к старому табло.
 */
@Component
public class BoardPublisher {

    private static final Logger log = LoggerFactory.getLogger(BoardPublisher.class);

    private final BoardService boardService;
    private final SimpMessagingTemplate template;

    BoardPublisher(BoardService boardService, SimpMessagingTemplate template) {
        this.boardService = boardService;
        this.template = template;
    }

    /** Вызывать после коммита (afterCommit): ошибка только в лог, ответ запроса не меняется. */
    public synchronized void publish() {
        try {
            template.convertAndSend("/topic/board", boardService.refresh());
        } catch (RuntimeException e) {
            log.error("WebSocket: не удалось отправить табло", e);
        }
    }
}
