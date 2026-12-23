package kg.foodcity.order.notify;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Бот включён, если задан {@code app.telegram.token} ({@code TELEGRAM_BOT_TOKEN}): пустой и {@code change-me} из
 * старого {@code .env.example} — выключен. Токен читается из Environment и никуда не подставляется строкой.
 */
class TelegramEnabled implements Condition {

    static boolean isEnabled(String token) {
        return token != null && !token.isBlank() && !"change-me".equals(token.trim());
    }

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return isEnabled(context.getEnvironment().getProperty("app.telegram.token"));
    }
}
