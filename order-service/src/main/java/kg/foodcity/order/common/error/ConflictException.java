package kg.foodcity.order.common.error;

import org.springframework.http.HttpStatus;

/** 409: действие противоречит текущему состоянию (дубликат, запрещённый переход статуса). */
public class ConflictException extends ApiException {

    public ConflictException(String detail) {
        super(HttpStatus.CONFLICT, "conflict", detail);
    }
}
