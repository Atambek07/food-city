package kg.foodcity.order.common.error;

import org.springframework.http.HttpStatus;

/** 403: роль подходит, но объект чужой (другая точка или зал), неверный X-Internal-Key или подпись. */
public class ForbiddenException extends ApiException {

    public ForbiddenException(String detail) {
        super(HttpStatus.FORBIDDEN, "forbidden", detail);
    }
}
