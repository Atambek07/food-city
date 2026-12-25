package kg.foodcity.core.menu;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import kg.foodcity.core.menu.dto.MenuCategoryResponse;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Кэш меню (Spring Cache, в памяти сервиса): ключ — id точки, значение — категории с блюдами и модификаторами
 * (решение Атамбека по BK-06). Точку ({@code isOpenNow}) и фильтр расписания (BK-07) сюда не кладём: они зависят
 * от текущего времени и считаются на каждый запрос.
 * <p>
 * Кэш сбрасывают сервисы категорий, блюд и модификаторов — после коммита своего изменения. До коммита другие
 * запросы ещё видят в БД старые данные и сразу положили бы их в кэш обратно.
 * <p>
 * Одна гонка остаётся и после этого: запрос меню начал читать БД до коммита, а положил результат в кэш уже после
 * сброса. Чтобы такое старое меню не прожило до следующего изменения, у каждой точки есть номер версии: сброс
 * увеличивает его, а запись в кэше помнит версию, при которой её начали собирать. Версия не совпала — запись
 * устарела, меню собираем заново.
 */
@Component
public class MenuCache {

    static final String NAME = "menu";

    private final Cache cache;
    private final ConcurrentMap<Long, AtomicLong> versions = new ConcurrentHashMap<>();

    public MenuCache(CacheManager cacheManager) {
        this.cache = Objects.requireNonNull(cacheManager.getCache(NAME), "Нет кэша " + NAME);
    }

    /** Меню точки из кэша. Нет его или устарело — собирает {@code loader} и кладёт результат в кэш. */
    public List<MenuCategoryResponse> get(Long venueId, Supplier<List<MenuCategoryResponse>> loader) {
        // версию читаем до чтения БД: изменение, закоммиченное позже, её обязательно увеличит
        long version = version(venueId).get();
        Entry cached = cache.get(venueId, Entry.class);
        if (cached != null && cached.version() == version) {
            return cached.categories();
        }
        List<MenuCategoryResponse> categories = loader.get();
        cache.put(venueId, new Entry(version, categories));
        return categories;
    }

    /**
     * Меню точки изменилось: сбросить кэш после коммита транзакции. Откатилась — сбрасывать нечего.
     * Вне транзакции — сразу.
     */
    public void evictAfterCommit(Long venueId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            evict(venueId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                evict(venueId);
            }
        });
    }

    /**
     * Меню всех точек изменилось (сброс стоп-листа, BK-07): сбросить весь кэш после коммита. Откатилась —
     * сбрасывать нечего. Вне транзакции — сразу.
     */
    public void evictAllAfterCommit() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            evictAll();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                evictAll();
            }
        });
    }

    private void evictAll() {
        // версия есть у каждой точки, чьё меню уже попадало в кэш, — значит, устареют все записи
        versions.values().forEach(AtomicLong::incrementAndGet);
        cache.clear();
    }

    private void evict(Long venueId) {
        version(venueId).incrementAndGet();
        cache.evict(venueId);
    }

    private AtomicLong version(Long venueId) {
        return versions.computeIfAbsent(venueId, id -> new AtomicLong());
    }

    /** Запись кэша: меню и версия точки, при которой его начали собирать. */
    private record Entry(long version, List<MenuCategoryResponse> categories) {
    }
}
