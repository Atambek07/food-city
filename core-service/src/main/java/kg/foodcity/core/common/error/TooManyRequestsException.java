package kg.foodcity.core.common.error;

import org.springframework.http.HttpStatus;

/** 429: превышен лимит запросов (заявки на бронь с одного IP). */
public class TooManyRequestsException extends ApiException {

    public TooManyRequestsException(String detail) {
        super(HttpStatus.TOO_MANY_REQUESTS, "too-many-requests", detail);
    }
}
