package kg.foodcity.core.table;

/** Тип места у стола (ТЗ v1.0 §6.8; типы 2 этажа со слов владельца — research/floor2_tables.md). */
public enum SeatType {
    /** Два дивана по 2 места друг напротив друга. */
    SOFA_4,
    /** Стулья 2 + 2. */
    CHAIRS_4,
    /** Стулья на двоих. */
    CHAIRS_2,
    /** Круглый: 2 стула + диван на 2. */
    ROUND_SOFA_4,
    /** У стены: 1 стул + диван на 1. */
    WALL_SOFA_2
}
