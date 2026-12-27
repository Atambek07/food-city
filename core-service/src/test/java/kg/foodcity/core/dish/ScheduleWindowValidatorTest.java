package kg.foodcity.core.dish;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.dish.dto.DishRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Проверка окна расписания в форме блюда (BK-07, замечание Атамбека к PR #37) на настоящем валидаторе, без Spring:
 * окно с одинаковыми началом и концом — ошибка у поля {@code availableTo}; одна граница, обе пустые, обычное окно и
 * окно через полночь — без ошибок. Остальные поля формы правильные, поэтому ошибка может быть только от окна.
 * Пустая клетка в таблице = null.
 */
class ScheduleWindowValidatorTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void createValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @ParameterizedTest(name = "окно {0}–{1} → ошибка у availableTo")
    @CsvSource({
            "10:00, 10:00",
            "00:00, 00:00",
            "23:59, 23:59",
    })
    void sameStartAndEndIsErrorOnAvailableTo(LocalTime from, LocalTime to) {
        Set<ConstraintViolation<DishRequest>> violations = validator.validate(dish(from, to));

        assertThat(violations).singleElement().satisfies(v -> {
            assertThat(v.getPropertyPath()).hasToString("availableTo");
            assertThat(v.getMessage()).isEqualTo("Начало и конец окна совпадают");
        });
    }

    @ParameterizedTest(name = "окно {0}–{1} → без ошибок")
    @CsvSource({
            // весь день
            ",      ",
            // только начало — до конца суток, только конец — с начала суток
            "18:00, ",
            ",      12:00",
            // обычное окно и окно через полночь
            "08:00, 12:00",
            "22:00, 02:00",
            // соседние минуты — уже не пустое окно
            "10:00, 10:01",
            "10:01, 10:00",
    })
    void otherWindowsAreAccepted(LocalTime from, LocalTime to) {
        assertThat(validator.validate(dish(from, to))).isEmpty();
    }

    private static DishRequest dish(LocalTime from, LocalTime to) {
        return new DishRequest(1L, new LocalizedText("Манты", "Манты"), null, new BigDecimal("350.00"), null, 20,
                List.of(), true, from, to, null, null, List.of(), false, false);
    }
}
