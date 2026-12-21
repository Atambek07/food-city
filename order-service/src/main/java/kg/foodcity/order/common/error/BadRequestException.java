package kg.foodcity.order.common.error;

import org.springframework.http.HttpStatus;

/** 400: данные прошли Bean Validation, но нарушают бизнес-правило (например, время вне часов работы). */
public class BadRequestException extends ApiException {

    public BadRequestException(String detail) {
        super(HttpStatus.BAD_REQUEST, "bad-request", detail);
    }
}
