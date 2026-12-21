package kg.foodcity.order.common.error;

import org.springframework.http.HttpStatus;

/** 404: объекта с таким id или токеном нет. */
public class NotFoundException extends ApiException {

    public NotFoundException(String detail) {
        super(HttpStatus.NOT_FOUND, "not-found", detail);
    }
}
