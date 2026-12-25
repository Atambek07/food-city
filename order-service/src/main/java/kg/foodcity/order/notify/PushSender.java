package kg.foodcity.order.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Отправка Web Push после коммита, в своём пуле (ТЗ §12: падение канала не ломает смену статуса). Нет шлюза
 * (ключи VAPID не заданы) — молчим. 404/410 — браузер отписался, подписку удаляем; остальные ошибки — только лог.
 */
@Component
class PushSender {

    private static final Logger log = LoggerFactory.getLogger(PushSender.class);

    private final ObjectProvider<PushGateway> gateway;
    private final PushSubscriptions subscriptions;

    PushSender(ObjectProvider<PushGateway> gateway, PushSubscriptions subscriptions) {
        this.gateway = gateway;
        this.subscriptions = subscriptions;
    }

    @Async("pushExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void send(PushMessage message) {
        PushGateway push = gateway.getIfAvailable();
        if (push == null) {
            return;
        }
        try {
            int status = push.send(message.target(), message.payload());
            if (status == 404 || status == 410) {
                subscriptions.delete(message.target().id());
                log.info("Web Push: подписка {} больше не действует ({}), удалена", message.target().id(), status);
            } else if (status >= 400) {
                log.warn("Web Push: сервис браузера ответил {} для подписки {}", status, message.target().id());
            }
        } catch (Exception e) {
            log.warn("Web Push: не удалось отправить подписке {}: {}", message.target().id(), e.toString());
        }
    }
}
