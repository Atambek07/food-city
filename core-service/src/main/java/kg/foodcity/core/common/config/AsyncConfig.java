package kg.foodcity.core.common.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Пулы потоков (ЛР 7, задания 2 и 6). Объявлены явно: свой бин Executor отключает пул Spring Boot по умолчанию.
 * <ul>
 * <li>{@code taskExecutor} — {@code @Async} без имени: уведомления о брони и отмена предзаказа в order;</li>
 * <li>{@code thumbnailExecutor} — миниатюры фото: один поток, чтобы сжатие картинок не отнимало оба ядра сервера у
 * запросов гостей;</li>
 * <li>{@code virtualThreadExecutor} — виртуальный поток на задачу: параллельные HTTP-вызовы order из планировщика
 * броней (BookingScheduler). Поток почти всё время ждёт сеть — виртуальные потоки для этого и сделаны.</li>
 * </ul>
 * При остановке приложения пулы доделывают начатые задачи до 20 с (как graceful shutdown веб-сервера).
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    @Bean
    public ThreadPoolTaskExecutor taskExecutor() {
        return pool("async-", 2, 4, 200);
    }

    @Bean
    public ThreadPoolTaskExecutor thumbnailExecutor() {
        return pool("thumb-", 1, 1, 1000);
    }

    @Bean(destroyMethod = "close")
    public ExecutorService virtualThreadExecutor() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("vt-", 0).factory());
    }

    private static ThreadPoolTaskExecutor pool(String prefix, int core, int max, int queue) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix(prefix);
        executor.setCorePoolSize(core);
        executor.setMaxPoolSize(max);
        executor.setQueueCapacity(queue);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        return executor;
    }
}
