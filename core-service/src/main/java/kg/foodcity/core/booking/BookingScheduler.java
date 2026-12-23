package kg.foodcity.core.booking;

import static kg.foodcity.core.setting.SettingKey.BOOKING_DEPOSIT_PAY_TIMEOUT;
import static kg.foodcity.core.setting.SettingKey.BOOKING_NO_SHOW_AFTER;
import static kg.foodcity.core.setting.SettingKey.BOOKING_PENDING_CANCEL_BEFORE;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.function.Consumer;
import kg.foodcity.core.setting.SettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Переходы броней по времени (ТЗ §6.6, decisions «Спам бронями», №27), раз в минуту. Сроки — из настроек ⚠.
 * Каждая бронь — отдельная транзакция ReservationService: сбой одной (например, order не вернул депозит) не
 * мешает остальным, она попадёт в следующий запуск.
 */
@Component
public class BookingScheduler {

    private static final Logger log = LoggerFactory.getLogger(BookingScheduler.class);

    private final ReservationRepository reservationRepository;
    private final ReservationService reservationService;
    private final SettingService settings;
    private final Clock clock;
    private final Duration reminderBefore;

    public BookingScheduler(ReservationRepository reservationRepository, ReservationService reservationService,
            SettingService settings, Clock clock, @Value("${app.booking.reminder-before}") Duration reminderBefore) {
        this.reservationRepository = reservationRepository;
        this.reservationService = reservationService;
        this.settings = settings;
        this.clock = clock;
        this.reminderBefore = reminderBefore;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void run() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        each(reservationRepository.idsCreatedBefore(ReservationStatus.AWAITING_DEPOSIT,
                now.minus(settings.getDuration(BOOKING_DEPOSIT_PAY_TIMEOUT))), reservationService::expireUnpaidDeposit);
        each(reservationRepository.idsStartingBefore(ReservationStatus.PENDING,
                now.plus(settings.getDuration(BOOKING_PENDING_CANCEL_BEFORE))), reservationService::cancelUnconfirmed);
        each(reservationRepository.idsStartingBefore(ReservationStatus.CONFIRMED,
                now.minus(settings.getDuration(BOOKING_NO_SHOW_AFTER))), reservationService::markNoShow);
        each(reservationRepository.idsEndingBefore(ReservationStatus.SEATED, now), reservationService::complete);
        each(reservationRepository.idsToRemind(now.plus(reminderBefore)), reservationService::remind);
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
