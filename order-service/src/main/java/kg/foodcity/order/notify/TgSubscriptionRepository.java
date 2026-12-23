package kg.foodcity.order.notify;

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
}
