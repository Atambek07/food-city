package kg.foodcity.order.common.error;

import java.util.List;
import kg.foodcity.order.common.error.GlobalExceptionHandler.FieldError;
import org.springframework.http.HttpStatus;

/** 400: данные прошли Bean Validation, но нарушают бизнес-правило (например, время вне часов работы). */
public class BadRequestException extends ApiException {

    private final List<FieldError> errors;

    public BadRequestException(String detail) {
        this(detail, List.of());
    }

    /** С ошибками по полям или позициям корзины ({@code items[2]}): уходят в {@code errors} ProblemDetail. */
    public BadRequestException(String detail, List<FieldError> errors) {
        super(HttpStatus.BAD_REQUEST, "bad-request", detail);
        this.errors = List.copyOf(errors);
    }

    public List<FieldError> getErrors() {
        return errors;
    }
}
