package kg.foodcity.order.notify;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Web Push включён, если заданы оба ключа VAPID ({@code VAPID_PUBLIC_KEY}, {@code VAPID_PRIVATE_KEY}): пустой ключ и
 * {@code change-me} из старого {@code .env.example} — выключен. Иначе заглушка падала при разборе ключа и
 * order-service не стартовал (как у Telegram: {@link TelegramEnabled}).
 */
class PushEnabled implements Condition {

    static boolean isSet(String key) {
        return key != null && !key.isBlank() && !"change-me".equals(key.trim());
    }

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Environment env = context.getEnvironment();
        return isSet(env.getProperty("app.push.public-key")) && isSet(env.getProperty("app.push.private-key"));
    }
}
