package kg.foodcity.core.venue.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Своя проверка Bean Validation для массива часов (как {@code @NotNull}, только с нашим правилом): день недели не
 * повторяется (UNIQUE в БД — одна строка на день) и закрытие позже открытия (CHECK в БД). Ошибка приходит как
 * обычная ошибка поля: 400 {@code /problems/validation}, поле {@code hours[i].dayOfWeek} или {@code hours[i].closeTime},
 * — до ограничений БД запрос не доходит.
 */
@Target({ElementType.PARAMETER, ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidWeekValidator.class)
public @interface ValidWeek {

    String message() default "Проверьте расписание";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
