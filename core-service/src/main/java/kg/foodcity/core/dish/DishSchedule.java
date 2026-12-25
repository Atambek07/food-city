package kg.foodcity.core.dish;

import java.time.LocalTime;

/**
 * Расписание блюда (ТЗ §6.2, BK-07): в какое время суток гость видит блюдо в меню и в поиске. Поля
 * {@code availableFrom}/{@code availableTo} — из BK-04, время — Asia/Bishkek. Правила — решения Атамбека по BK-07:
 * <ul>
 *   <li>обе границы пустые — блюдо видно весь день;</li>
 *   <li>начало окна входит, конец — нет: завтрак 05:00–12:00 в 12:00 уже не виден;</li>
 *   <li>{@code from > to} — окно через полночь: 22:00–02:00 видно в 23:00 и в 01:00;</li>
 *   <li>задана одна граница — с другой стороны окно открыто: только {@code from} — до конца суток,
 *       только {@code to} — с начала суток;</li>
 *   <li>{@code from = to} — окно нулевой длины: по правилу «начало входит, конец нет» блюдо не видно никогда.
 *       Форма блюда такое окно не принимает (400 у {@code availableTo}, {@link kg.foodcity.core.dish.dto.ScheduleWindow}),
 *       правило осталось страховкой для записей, сохранённых до этой проверки.</li>
 * </ul>
 * То же правило повторяет SQL поиска ({@link DishRepository#search}); тесты меню и поиска проверяют одни и те же
 * случаи, чтобы два места не разошлись.
 */
public final class DishSchedule {

    private DishSchedule() {
    }

    /** Видно ли блюдо с окном {@code from}–{@code to} в момент {@code now} (время суток по Бишкеку). */
    public static boolean isVisibleAt(LocalTime from, LocalTime to, LocalTime now) {
        if (from == null && to == null) {
            return true;
        }
        if (to == null) {
            return !now.isBefore(from);
        }
        if (from == null) {
            return now.isBefore(to);
        }
        if (from.isBefore(to)) {
            return !now.isBefore(from) && now.isBefore(to);
        }
        if (from.isAfter(to)) {
            // через полночь: вечерняя часть (с from до конца суток) или утренняя (с начала суток до to)
            return !now.isBefore(from) || now.isBefore(to);
        }
        // from = to: окно нулевой длины
        return false;
    }
}
