package kg.foodcity.core.venue.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import kg.foodcity.core.venue.VenueSchedule;

/**
 * Правила {@link ValidWeek}. Пустые поля и неверный формат здесь пропускаем: о них уже сообщают
 * {@code @NotNull} и {@code @Pattern} на {@link VenueHoursRequest}, второй раз ту же ошибку не показываем.
 */
public class ValidWeekValidator implements ConstraintValidator<ValidWeek, List<VenueHoursRequest>> {

    private static final Pattern OPEN = Pattern.compile(VenueHoursRequest.OPEN_TIME);
    private static final Pattern CLOSE = Pattern.compile(VenueHoursRequest.CLOSE_TIME);

    @Override
    public boolean isValid(List<VenueHoursRequest> week, ConstraintValidatorContext context) {
        if (week == null) {
            return true;
        }
        // своё сообщение у каждой ошибки вместо общего «Проверьте расписание»
        context.disableDefaultConstraintViolation();
        boolean valid = true;
        Set<Integer> days = new HashSet<>();
        for (int i = 0; i < week.size(); i++) {
            VenueHoursRequest day = week.get(i);
            if (day == null) {
                continue;
            }
            if (day.dayOfWeek() != null && !days.add(day.dayOfWeek())) {
                valid = false;
                fieldError(context, i, "dayOfWeek", "Этот день недели уже есть в расписании");
            }
            if (isTime(OPEN, day.openTime()) && isTime(CLOSE, day.closeTime())
                    && VenueSchedule.minutes(day.openTime()) >= VenueSchedule.minutes(day.closeTime())) {
                valid = false;
                fieldError(context, i, "closeTime", "Время закрытия должно быть позже открытия (до полуночи — 24:00)");
            }
        }
        return valid;
    }

    private static boolean isTime(Pattern format, String time) {
        return time != null && format.matcher(time).matches();
    }

    /** Ошибка у поля элемента массива: путь {@code hours[i].field}, как у ошибок {@code @NotNull} внутри элемента. */
    private static void fieldError(ConstraintValidatorContext context, int index, String field, String message) {
        context.buildConstraintViolationWithTemplate(message)
                .addPropertyNode(field).inIterable().atIndex(index)
                .addConstraintViolation();
    }
}
