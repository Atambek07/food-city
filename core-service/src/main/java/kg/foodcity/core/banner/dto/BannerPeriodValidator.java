package kg.foodcity.core.banner.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Правило {@link BannerPeriod}. Ошибку привязываем к полю {@code endsAt}: так она попадает в массив {@code errors}
 * рядом с остальными ошибками полей (общий обработчик берёт только ошибки полей).
 */
public class BannerPeriodValidator implements ConstraintValidator<BannerPeriod, BannerRequest> {

    @Override
    public boolean isValid(BannerRequest request, ConstraintValidatorContext context) {
        // нет формы или хотя бы одна граница пустая — без ограничения с этой стороны, это можно
        if (request == null || request.startsAt() == null || request.endsAt() == null) {
            return true;
        }
        // сравниваем моменты времени: 10:00+06:00 и 04:00Z — одно и то же, такой период нулевой длины
        if (request.endsAt().isAfter(request.startsAt())) {
            return true;
        }
        // ошибка по умолчанию — на всю форму, без поля; заменяем её ошибкой у endsAt с тем же текстом
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
                .addPropertyNode("endsAt")
                .addConstraintViolation();
        return false;
    }
}
