package kg.foodcity.order.notify;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface TgSubscriptionRepository extends JpaRepository<TgSubscription, Long> {

    /** Подписка без гонки: повторный или параллельный /start того же чата ничего не дублирует. */
    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO tg_subscription (subject_type, subject_token, chat_id) VALUES (:type, :token, :chatId)
            ON CONFLICT ON CONSTRAINT tg_subscription_once DO NOTHING""", nativeQuery = true)
    void subscribe(String type, String token, long chatId);

    @Query("select s.chatId from TgSubscription s where s.subjectType = :type and s.subjectToken = :token")
    List<Long> findChatIds(TgSubscription.SubjectType type, String token);

    long countByChatId(long chatId);

    @Query("select s.subjectToken from TgSubscription s where s.chatId = :chatId and s.subjectType = :type")
    List<String> findTokens(long chatId, TgSubscription.SubjectType type);

    boolean existsBySubjectTypeAndSubjectTokenAndChatId(TgSubscription.SubjectType type, String token, long chatId);

    /** {@code /stop} и «бот заблокирован» (403): чат больше ничего не получает. */
    @Modifying
    @Transactional
    @Query(value = "DELETE FROM tg_subscription WHERE chat_id = :chatId", nativeQuery = true)
    int deleteByChat(long chatId);

    /** Ретенция: подписки старше срока ⚠ {@code telegram.subscription.retention}. */
    @Modifying
    @Transactional
    @Query(value = "DELETE FROM tg_subscription WHERE created_at < :before", nativeQuery = true)
    int deleteCreatedBefore(OffsetDateTime before);

    /** Заказ завершён или отменён и создан раньше {@code before}: сообщений по нему больше не будет. */
    @Modifying
    @Transactional
    @Query(value = """
            DELETE FROM tg_subscription s USING orders o
            WHERE s.subject_type = 'ORDER' AND s.subject_token = o.public_token
              AND o.status IN ('COMPLETED', 'CANCELLED') AND o.created_at < :before""", nativeQuery = true)
    int deleteFinishedOrders(OffsetDateTime before);

    /** 1 — ключ новый (отправляем), 0 — повтор (дубль не шлём). */
    @Modifying
    @Transactional
    @Query(value = "INSERT INTO notify_dedup (dedup_key) VALUES (:key) ON CONFLICT DO NOTHING", nativeQuery = true)
    int rememberNotify(String key);

    @Modifying
    @Transactional
    @Query(value = "DELETE FROM notify_dedup WHERE created_at < :before", nativeQuery = true)
    int forgetNotifyBefore(OffsetDateTime before);
}
