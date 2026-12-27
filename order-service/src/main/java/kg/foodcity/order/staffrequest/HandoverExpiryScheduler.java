package kg.foodcity.order.staffrequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Просрочка передачи стола (R5a): не подтвердили за {@code staff.handover.timeout} — стол остаётся у прежнего. */
@Component
public class HandoverExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(HandoverExpiryScheduler.class);

    private final StaffRequestService service;

    public HandoverExpiryScheduler(StaffRequestService service) {
        this.service = service;
    }

    // shortcut: точность — период проверки (1 мин); принятие после срока всё равно отклонит сам accept
    @Scheduled(fixedDelayString = "${app.staff.handover-check-delay:PT1M}")
    public void expireOverdue() {
        for (Long id : service.overdueHandovers()) {
            try {
                service.expire(id);
            } catch (RuntimeException e) {
                log.error("Просрочка запроса {} не записана, повторим при следующем запуске", id, e);
            }
        }
    }
}
