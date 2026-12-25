package kg.foodcity.core.common.i18n;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Текст на двух языках (ТЗ §3 «KG + RU полностью»): пара колонок {@code *_kg}, {@code *_ru} в БД.
 * API отдаёт обе версии сразу, фронт переключает язык без нового запроса (docs/openapi/common.yaml).
 * Один тип и для названий, и для описаний, поэтому предел длины — по описанию: 1000 символов.
 */
public record LocalizedText(
        @NotBlank(message = "Заполните текст на кыргызском")
        @Size(max = 1000, message = "Текст на кыргызском — не длиннее 1000 символов") String kg,
        @NotBlank(message = "Заполните текст на русском")
        @Size(max = 1000, message = "Текст на русском — не длиннее 1000 символов") String ru) {

    /** Для необязательных полей (описание): обе колонки пустые — значит, текста нет. */
    public static LocalizedText ofNullable(String kg, String ru) {
        return kg == null && ru == null ? null : new LocalizedText(kg, ru);
    }
}
