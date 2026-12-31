package kg.foodcity.order.common.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

/** Отправка после коммита не бросает исключений: статус уже сохранён, ответ не должен стать 500. */
@ExtendWith(OutputCaptureExtension.class)
class WsPublisherTest {

    @Test
    void anyBrokerFailureIsOnlyLogged(CapturedOutput output) {
        SimpMessagingTemplate template = mock(SimpMessagingTemplate.class);
        doThrow(new IllegalStateException("брокер остановлен")).when(template).convertAndSend(eq("/topic/x"), any(Object.class));

        assertThatCode(() -> new WsPublisher(template).send(new WsEvent("/topic/x", "payload")))
                .doesNotThrowAnyException();
        assertThat(output).contains("WebSocket: не удалось отправить в /topic/x");
    }

    @Test
    void userQueueFailureIsOnlyLogged(CapturedOutput output) {
        SimpMessagingTemplate template = mock(SimpMessagingTemplate.class);
        doThrow(new IllegalStateException("брокер остановлен")).when(template)
                .convertAndSendToUser(eq("42"), eq("/queue/notifications"), any(Object.class));

        assertThatCode(() -> new WsPublisher(template).sendToUser(new UserWsEvent("42", "payload")))
                .doesNotThrowAnyException();
        assertThat(output).contains("WebSocket: не удалось отправить пользователю 42");
    }
}
