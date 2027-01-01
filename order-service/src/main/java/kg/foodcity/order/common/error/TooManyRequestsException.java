package kg.foodcity.order.common.error;

import org.springframework.http.HttpStatus;

/** 429: превышен лимит запросов (анонимные заказы с одного IP). */
public class TooManyRequestsException extends ApiException {

    public TooManyRequestsException(String detail) {
        super(HttpStatus.TOO_MANY_REQUESTS, "too-many-requests", detail);
    }
}
