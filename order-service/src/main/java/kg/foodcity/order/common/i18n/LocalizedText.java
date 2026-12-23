package kg.foodcity.order.common.i18n;

/**
 * Текст на двух языках (ТЗ §3 «KG + RU полностью»), схема {@code LocalizedText} в docs/openapi/common.yaml.
 * Копия record из core-service (общего модуля нет намеренно).
 */
public record LocalizedText(String kg, String ru) {
}
