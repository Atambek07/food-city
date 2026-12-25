package kg.foodcity.core.modifier;

/**
 * Тип группы модификаторов (ТЗ §6.2). SINGLE — гость выбирает ровно один вариант из группы (вкус, объём),
 * MULTI — несколько (добавки к чаю). Значения совпадают с CHECK {@code modifier_group_type_ck} в V6;
 * неизвестное значение в JSON → 400.
 */
public enum ModifierType {
    SINGLE, MULTI
}
