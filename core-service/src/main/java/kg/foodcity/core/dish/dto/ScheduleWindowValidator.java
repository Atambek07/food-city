package kg.foodcity.core.dish.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Правило {@link ScheduleWindow}: если в форме блюда заданы обе границы окна и они равны — ошибка. Ошибку
 * привязываем к полю {@code availableTo}: так она попадает в массив {@code errors} рядом с остальными ошибками полей
 * (общий обработчик берёт только ошибки полей).
 */
public class ScheduleWindowValidator implements ConstraintValidator<ScheduleWindow, DishRequest> {

    @Override
    public boolean isValid(DishRequest request, ConstraintValidatorContext context) {
        // нет формы или хотя бы одна граница пустая — окно открыто с этой стороны, это можно
        if (request == null || request.availableFrom() == null || request.availableTo() == null) {
            return true;
        }
        // from < to — обычное окно, from > to — через полночь; плохо только from = to
        if (!request.availableFrom().equals(request.availableTo())) {
            return true;
        }
        // ошибка по умолчанию — на всю форму, без поля; заменяем её ошибкой у availableTo с тем же текстом
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
                .addPropertyNode("availableTo")
                .addConstraintViolation();
        return false;
    }
}
