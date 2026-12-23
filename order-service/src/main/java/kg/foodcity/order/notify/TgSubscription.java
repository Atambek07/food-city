package kg.foodcity.order.notify;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Чат Telegram, подписанный на заказ или бронь по секретному токену (ТЗ §12). */
@Entity
@Table(name = "tg_subscription")
public class TgSubscription {

    public enum SubjectType { ORDER, RESERVATION }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    private SubjectType subjectType;

    private String subjectToken;
    private long chatId;

    public long getChatId() {
        return chatId;
    }
}
