package kg.foodcity.order.setting;

/**
 * Ключи настроек order-service (docs/settings.md). Константа вместо строки: опечатка в ключе — ошибка компиляции.
 * Новый ключ = константа здесь + строка в новой миграции Flyway.
 */
public enum SettingKey {

    WORKDAY_START("workday.start"),
    DELIVERY_ENABLED("delivery.enabled"),
    DELIVERY_FEE("delivery.fee"),
    DELIVERY_FREE_FROM("delivery.free_from"),
    DELIVERY_MIN_TOTAL("delivery.min_total"),
    PAYMENT_ONLINE_TIMEOUT("payment.online.timeout"),
    CASHIER_UNPAID_PER_PHONE("cashier.unpaid_per_phone"),
    ORDER_NUMBER_PREFIX("order.number.prefix"),
    ORDER_NUMBER_DIGITS("order.number.digits"),
    LOYALTY_EARN_RATE("loyalty.earn_rate"),
    LOYALTY_MAX_SPEND_SHARE("loyalty.max_spend_share"),
    TELEGRAM_SUBSCRIPTION_RETENTION("telegram.subscription.retention"),
    /** Гость сам оформляет заказ за столом по QR (ТЗ v1.0 §3): по умолчанию выключено, заказ в зале принимает официант. */
    GUEST_QR_ORDERING_ENABLED("guest.qr_ordering.enabled"),
    STAFF_HANDOVER_TIMEOUT("staff.handover.timeout"),
    STAFF_TASK_TIMEOUT("staff.task.timeout"),
    ALERT_BILL_WAIT("alert.bill_wait"),
    ALERT_READY_WAIT("alert.ready_wait"),
    ALERT_NO_ORDER_WAIT("alert.no_order_wait"),
    ALERT_WAITER_MAX_TABLES("alert.waiter_max_tables"),
    GUEST_CALL_COOLDOWN("guest.call.cooldown"),
    ALERT_GUEST_WAIT("alert.guest_wait");

    private final String key;

    SettingKey(String key) {
        this.key = key;
    }

    /** Ключ, как он записан в колонке {@code setting.key}. */
    public String key() {
        return key;
    }
}
