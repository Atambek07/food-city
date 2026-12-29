package kg.foodcity.core.auth;

/** Роли ТЗ §4. Гость — не роль, а отсутствие токена. Имя константы = значение в БД и в JWT (claim {@code role}). */
public enum Role {
    CUSTOMER, COOK, VENUE_MANAGER, WAITER, CASHIER, ADMIN,
    /** Администратор своего этажа (решение 29.12): «Зал» только своего зала, без админки. */
    FLOOR_ADMIN
}
