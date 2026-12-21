package kg.foodcity.core.common.i18n;

import jakarta.validation.constraints.NotBlank;

/**
 * Текст на двух языках (ТЗ §3 «KG + RU полностью»): пара колонок {@code *_kg}, {@code *_ru} в БД.
 * API отдаёт обе версии сразу, фронт переключает язык без нового запроса (docs/openapi/common.yaml).
 */
public record LocalizedText(
        @NotBlank(message = "Заполните текст на кыргызском") String kg,
        @NotBlank(message = "Заполните текст на русском") String ru) {

    /** Для необязательных полей (описание): обе колонки пустые — значит, текста нет. */
    public static LocalizedText ofNullable(String kg, String ru) {
        return kg == null && ru == null ? null : new LocalizedText(kg, ru);
    }
}
