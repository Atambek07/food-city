package kg.foodcity.core.dish.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Проверка окна расписания в форме блюда (BK-07, замечание Атамбека к PR #37): начало и конец окна не могут
 * совпадать. Окно 10:00–10:00 — нулевой длины, по правилу {@link kg.foodcity.core.dish.DishSchedule} блюдо с ним не
 * видно никогда; менеджер ставит такое по ошибке, и блюдо молча пропадает. Поэтому форма его не принимает: 400
 * {@code /problems/validation} с ошибкой у поля {@code availableTo}.
 * <p>
 * Аннотация на всей форме, а не на поле: проверке нужны обе границы сразу. Одна граница, обе пустые и
 * {@code from > to} (окно через полночь) — разрешены.
 */
@Documented
@Constraint(validatedBy = ScheduleWindowValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ScheduleWindow {

    String message() default "Начало и конец окна совпадают";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
