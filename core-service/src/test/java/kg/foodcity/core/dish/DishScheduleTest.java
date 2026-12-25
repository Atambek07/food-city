package kg.foodcity.core.dish;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Правило расписания блюда (BK-07, решения Атамбека): начало окна входит, конец нет; from > to — через полночь;
 * одна граница — открыто с другой стороны; from = to — пустое окно. Пустая клетка в таблице = null.
 */
class DishScheduleTest {

    @ParameterizedTest(name = "окно {0}–{1}, сейчас {2} → видно: {3}")
    @CsvSource({
            // весь день
            ",      ,      00:00, true",
            ",      ,      23:59, true",
            // завтрак 05:00–12:00 (критерий карточки: в 09:00 виден, в 13:00 нет)
            "05:00, 12:00, 09:00, true",
            "05:00, 12:00, 13:00, false",
            "05:00, 12:00, 05:00, true",
            "05:00, 12:00, 04:59, false",
            "05:00, 12:00, 11:59, true",
            "05:00, 12:00, 12:00, false",
            // через полночь 22:00–02:00
            "22:00, 02:00, 23:00, true",
            "22:00, 02:00, 22:00, true",
            "22:00, 02:00, 00:00, true",
            "22:00, 02:00, 01:59, true",
            "22:00, 02:00, 02:00, false",
            "22:00, 02:00, 03:00, false",
            "22:00, 02:00, 21:59, false",
            // только начало — до конца суток
            "18:00,      , 18:00, true",
            "18:00,      , 23:59, true",
            "18:00,      , 17:59, false",
            "18:00,      , 00:00, false",
            // только конец — с начала суток
            ",      12:00, 00:00, true",
            ",      12:00, 11:59, true",
            ",      12:00, 12:00, false",
            // пустое окно
            "10:00, 10:00, 10:00, false",
            "10:00, 10:00, 09:00, false",
    })
    void visibleOnlyInsideWindow(LocalTime from, LocalTime to, LocalTime now, boolean visible) {
        assertThat(DishSchedule.isVisibleAt(from, to, now)).isEqualTo(visible);
    }
}
