package kg.foodcity.core.banner.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Период показа баннера (ТЗ §9: {@code CHECK (ends_at > starts_at)}): если заданы обе границы, конец должен быть
 * строго позже начала. Иначе — 400 {@code /problems/validation} с понятным текстом у поля {@code endsAt}, а не 500
 * от ограничения в БД. Одна граница или обе пустые — можно.
 * <p>
 * Аннотация на всей форме, а не на поле: проверке нужны обе границы сразу (как {@code @ScheduleWindow} у блюда).
 */
@Documented
@Constraint(validatedBy = BannerPeriodValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface BannerPeriod {

    String message() default "Конец показа должен быть позже начала";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
