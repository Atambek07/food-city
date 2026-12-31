package kg.foodcity.core.booking;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import kg.foodcity.core.setting.SettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import static kg.foodcity.core.setting.SettingKey.BOOKING_DEPOSIT_PAY_TIMEOUT;
import static kg.foodcity.core.setting.SettingKey.BOOKING_NO_SHOW_AFTER;
import static kg.foodcity.core.setting.SettingKey.BOOKING_PENDING_CANCEL_BEFORE;
import static kg.foodcity.core.setting.SettingKey.BOOKING_REMINDER_BEFORE;

/**
 * Переходы броней по времени (ТЗ §6.6, decisions «Спам бронями», №27), раз в минуту. Сроки — из настроек ⚠.
 * Каждая бронь — отдельная короткая транзакция ReservationTx: сбой одной не мешает остальным. Возврат и закрытие
 * депозитов в order — после коммита, повторяются до успеха или до лимита попыток.
 * <p>
 * Вызовы order (возврат депозита, отмена предзаказа) идут параллельно на виртуальных потоках (ЛР 7, задание 2): у
 * каждого тайм-аут 2 с, и по очереди 20 броней при недоступном order заняли бы 40 с и больше. Общее ожидание —
 * не дольше 10 с; кто не успел — повторит следующий запуск. Сбой одной брони не мешает
 * остальным.
 */
@Component
public class BookingScheduler {

    private static final Logger log = LoggerFactory.getLogger(BookingScheduler.class);

    private final ReservationRepository reservationRepository;
    private final ReservationService reservationService;
    private final ReservationTx tx;
    private final SettingService settings;
    private final Clock clock;
    private final ExecutorService virtualThreads;

    /** Предел ожидания параллельных вызовов order за один запуск; тест ставит меньше. */
    long remoteTimeoutMillis = 10_000;
    /**
     * Одновременно не больше 8 броней: каждая ещё пишет в БД, а пул соединений Hikari — 10. Без предела сотня
     * виртуальных потоков стояла бы в очереди за соединением, а order получил бы сотню запросов разом.
     */
    static final int MAX_PARALLEL = 8;

    public BookingScheduler(ReservationRepository reservationRepository, ReservationService reservationService,
            ReservationTx tx, SettingService settings, Clock clock,
            @Qualifier("virtualThreadExecutor") ExecutorService virtualThreads) {
        this.virtualThreads = virtualThreads;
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
        inParallel("депозиты", reservationRepository.idsWithDepositAction(), reservationService::runDepositAction);
        inParallel("предзаказы", reservationRepository.idsWithPreorderCancel(), reservationService::runPreorderCancel);
    }

    /**
     * {@code CompletableFuture.runAsync} на виртуальных потоках, у каждой задачи {@code orTimeout}: не успела — в лог,
     * остальные не ждут её и не падают. Метод возвращается, когда все задачи закончились или вышло время.
     */
    void inParallel(String what, List<Long> ids, Consumer<Long> action) {
        if (ids.isEmpty()) {
            return;
        }
        long start = System.nanoTime();
        Semaphore slots = new Semaphore(MAX_PARALLEL);
        CompletableFuture<?>[] tasks = ids.stream()
                .map(id -> CompletableFuture.runAsync(() -> withSlot(slots, () -> action.accept(id)), virtualThreads)
                        .orTimeout(remoteTimeoutMillis, TimeUnit.MILLISECONDS)
                        .exceptionally(e -> {
                            log.warn("Планировщик броней ({}): бронь {} пропущена до следующего запуска: {}", what, id,
                                    e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                            return null;
                        }))
                .toArray(CompletableFuture[]::new);
        CompletableFuture.allOf(tasks).join();
        log.info("Планировщик броней ({}): {} шт. за {} мс", what, ids.size(),
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
    }

    private static void withSlot(Semaphore slots, Runnable task) {
        try {
            slots.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Прервано ожидание очереди", e);
        }
        try {
            task.run();
        } finally {
            slots.release();
        }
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
