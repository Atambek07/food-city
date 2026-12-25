package kg.foodcity.core.dish;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Раз в минуту проверяет, не начался ли новый рабочий день, и тогда сбрасывает стоп-лист (BK-07). Вся логика —
 * в {@link StopListService#resetStopList()}: метод с транзакцией лежит в другом бине, иначе вызов изнутри класса
 * прошёл бы мимо {@code @Transactional}. Ошибку Spring запишет в лог, а через минуту попробует снова.
 * В тестах планировщик выключен ({@code app.scheduling.enabled=false}) — тесты зовут сброс сами.
 */
@Component
public class StopListScheduler {

    private final StopListService stopListService;

    public StopListScheduler(StopListService stopListService) {
        this.stopListService = stopListService;
    }

    @Scheduled(cron = "0 * * * * *", zone = "Asia/Bishkek")
    public void run() {
        stopListService.resetStopList();
    }
}
