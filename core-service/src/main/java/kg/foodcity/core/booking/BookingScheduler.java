package kg.foodcity.core.booking;

import static kg.foodcity.core.setting.SettingKey.BOOKING_DEPOSIT_PAY_TIMEOUT;
import static kg.foodcity.core.setting.SettingKey.BOOKING_NO_SHOW_AFTER;
import static kg.foodcity.core.setting.SettingKey.BOOKING_PENDING_CANCEL_BEFORE;
import static kg.foodcity.core.setting.SettingKey.BOOKING_REMINDER_BEFORE;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.function.Consumer;
import kg.foodcity.core.setting.SettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Переходы броней по времени (ТЗ §6.6, decisions «Спам бронями», №27), раз в минуту. Сроки — из настроек ⚠.
 * Каждая бронь — отдельная короткая транзакция ReservationTx: сбой одной не мешает остальным. Возврат и закрытие
 * депозитов в order — после коммита, повторяются до успеха или до лимита попыток.
 */
@Component
public class BookingScheduler {

    private static final Logger log = LoggerFactory.getLogger(BookingScheduler.class);

    private final ReservationRepository reservationRepository;
    private final ReservationService reservationService;
    private final ReservationTx tx;
    private final SettingService settings;
    private final Clock clock;

    public BookingScheduler(ReservationRepository reservationRepository, ReservationService reservationService,
            ReservationTx tx, SettingService settings, Clock clock) {
        this.reservationRepository = reservationRepository;
        this.reservationService = reservationService;
        this.tx = tx;
        this.settings = settings;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void run() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        Duration pendingBefore = settings.getDuration(BOOKING_PENDING_CANCEL_BEFORE);
        Duration noShowAfter = settings.getDuration(BOOKING_NO_SHOW_AFTER);
        each(reservationRepository.idsCreatedBefore(ReservationStatus.AWAITING_DEPOSIT,
                now.minus(settings.getDuration(BOOKING_DEPOSIT_PAY_TIMEOUT))), tx::expireUnpaidDeposit);
        each(reservationRepository.idsStartingBefore(ReservationStatus.PENDING, now.plus(pendingBefore)),
                id -> tx.cancelUnconfirmed(id, pendingBefore, noShowAfter));
        each(reservationRepository.idsStartingBefore(ReservationStatus.CONFIRMED, now.minus(noShowAfter)),
                tx::markNoShow);
        each(reservationRepository.idsEndingBefore(ReservationStatus.SEATED, now), tx::complete);
        each(reservationRepository.idsToRemind(now, now.plus(settings.getDuration(BOOKING_REMINDER_BEFORE))),
                tx::remind);
        // возвраты и закрытия депозитов, которые не прошли сразу (и только что поставленные отменами выше)
        each(reservationRepository.idsWithDepositAction(), reservationService::runDepositAction);
        each(reservationRepository.idsWithPreorderCancel(), reservationService::runPreorderCancel);
    }

    private static void each(List<Long> ids, Consumer<Long> action) {
        for (Long id : ids) {
            try {
                action.accept(id);
            } catch (RuntimeException e) {
                log.warn("Планировщик броней: бронь {} пропущена до следующего запуска: {}", id, e.getMessage());
            }
        }
    }
}
