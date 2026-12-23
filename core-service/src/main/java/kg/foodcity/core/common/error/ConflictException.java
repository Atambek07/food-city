package kg.foodcity.core.common.error;

import org.springframework.http.HttpStatus;

/** 409: действие противоречит текущему состоянию (дубликат, запрещённый переход статуса). */
public class ConflictException extends ApiException {

    public ConflictException(String detail) {
        super(HttpStatus.CONFLICT, "conflict", detail);
    }

    /** 409 со своим кодом {@code type = /problems/<code>}: второй сервис различает причины (deposit-paid, AT-10b). */
    public ConflictException(String code, String detail) {
        super(HttpStatus.CONFLICT, code, detail);
    }
}
