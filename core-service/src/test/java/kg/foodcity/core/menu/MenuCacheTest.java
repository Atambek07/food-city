package kg.foodcity.core.menu;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import kg.foodcity.core.common.i18n.LocalizedText;
import kg.foodcity.core.menu.dto.MenuCategoryResponse;
import org.junit.jupiter.api.Test;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

/** Unit-тест кэша меню: без Spring и БД. Когда меню берётся из кэша, когда собирается заново. */
class MenuCacheTest {

    static final long KESE = 1L;
    static final long TEZ_TEZ = 2L;

    final MenuCache menuCache = new MenuCache(new ConcurrentMapCacheManager());

    @Test
    void menuIsBuiltOncePerVenueThenComesFromCache() {
        CountingLoader kese = new CountingLoader("Горячее");
        CountingLoader tezTez = new CountingLoader("Пицца");

        assertThat(name(menuCache.get(KESE, kese))).isEqualTo("Горячее");
        assertThat(name(menuCache.get(KESE, kese))).isEqualTo("Горячее");
        assertThat(name(menuCache.get(TEZ_TEZ, tezTez))).isEqualTo("Пицца");

        assertThat(kese.calls.get()).isEqualTo(1);
        assertThat(tezTez.calls.get()).isEqualTo(1);
    }

    @Test
    void evictAfterCommitWaitsForCommitAndTouchesOnlyThatVenue() {
        CountingLoader kese = new CountingLoader("Горячее");
        CountingLoader tezTez = new CountingLoader("Пицца");
        menuCache.get(KESE, kese);
        menuCache.get(TEZ_TEZ, tezTez);

        // изменение откатилось — сбрасывать нечего
        inTransaction(() -> menuCache.evictAfterCommit(KESE), false);
        menuCache.get(KESE, kese);
        assertThat(kese.calls.get()).isEqualTo(1);

        // до коммита кэш ещё старый, после коммита — сброшен
        inTransaction(() -> {
            menuCache.evictAfterCommit(KESE);
            menuCache.get(KESE, kese);
            assertThat(kese.calls.get()).isEqualTo(1);
        }, true);
        menuCache.get(KESE, kese);
        assertThat(kese.calls.get()).isEqualTo(2);

        // меню другой точки не тронуто
        menuCache.get(TEZ_TEZ, tezTez);
        assertThat(tezTez.calls.get()).isEqualTo(1);
    }

    /** Сброс стоп-листа (BK-07) меняет меню всех точек: после коммита кэш сброшен у каждой, после отката — ни у одной. */
    @Test
    void evictAllAfterCommitClearsEveryVenueOnlyAfterCommit() {
        CountingLoader kese = new CountingLoader("Горячее");
        CountingLoader tezTez = new CountingLoader("Пицца");
        menuCache.get(KESE, kese);
        menuCache.get(TEZ_TEZ, tezTez);

        inTransaction(menuCache::evictAllAfterCommit, false);
        menuCache.get(KESE, kese);
        menuCache.get(TEZ_TEZ, tezTez);
        assertThat(kese.calls.get()).isEqualTo(1);
        assertThat(tezTez.calls.get()).isEqualTo(1);

        inTransaction(() -> {
            menuCache.evictAllAfterCommit();
            menuCache.get(KESE, kese);
            assertThat(kese.calls.get()).isEqualTo(1);
        }, true);
        menuCache.get(KESE, kese);
        menuCache.get(TEZ_TEZ, tezTez);
        assertThat(kese.calls.get()).isEqualTo(2);
        assertThat(tezTez.calls.get()).isEqualTo(2);

        // вне транзакции — сразу
        menuCache.evictAllAfterCommit();
        menuCache.get(TEZ_TEZ, tezTez);
        assertThat(tezTez.calls.get()).isEqualTo(3);
    }

    /** Гонка, как ниже, но со сбросом всего кэша: меню, собранное во время сброса, в кэше не задерживается. */
    @Test
    void menuReadDuringResetOfAllVenuesIsNotServedFromCacheLater() {
        AtomicInteger calls = new AtomicInteger();
        Supplier<List<MenuCategoryResponse>> loader = () -> {
            if (calls.incrementAndGet() == 1) {
                menuCache.evictAllAfterCommit();
                return menu("Старое");
            }
            return menu("Новое");
        };

        assertThat(name(menuCache.get(KESE, loader))).isEqualTo("Старое");
        assertThat(name(menuCache.get(KESE, loader))).isEqualTo("Новое");
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void outsideTransactionEvictIsImmediate() {
        CountingLoader kese = new CountingLoader("Горячее");
        menuCache.get(KESE, kese);

        menuCache.evictAfterCommit(KESE);
        menuCache.get(KESE, kese);

        assertThat(kese.calls.get()).isEqualTo(2);
    }

    /**
     * Гонка: меню начали собирать до коммита изменения, а положили в кэш после сброса. Этот ответ уходит гостю
     * как есть (он читал БД до изменения), но в кэше не задерживается: следующий запрос собирает меню заново.
     */
    @Test
    void menuReadDuringChangeIsNotServedFromCacheLater() {
        AtomicInteger calls = new AtomicInteger();
        Supplier<List<MenuCategoryResponse>> loader = () -> {
            if (calls.incrementAndGet() == 1) {
                // пока «читали БД», менеджер сохранил изменение, и кэш сбросился
                menuCache.evictAfterCommit(KESE);
                return menu("Старое");
            }
            return menu("Новое");
        };

        assertThat(name(menuCache.get(KESE, loader))).isEqualTo("Старое");
        assertThat(name(menuCache.get(KESE, loader))).isEqualTo("Новое");
        assertThat(name(menuCache.get(KESE, loader))).isEqualTo("Новое");
        assertThat(calls.get()).isEqualTo(2);
    }

    /** Сборщик меню, который считает, сколько раз его вызвали (= сколько раз «читали БД»). */
    static final class CountingLoader implements Supplier<List<MenuCategoryResponse>> {

        final AtomicInteger calls = new AtomicInteger();
        final String name;

        CountingLoader(String name) {
            this.name = name;
        }

        @Override
        public List<MenuCategoryResponse> get() {
            calls.incrementAndGet();
            return menu(name);
        }
    }

    private static List<MenuCategoryResponse> menu(String category) {
        return List.of(new MenuCategoryResponse(10L, KESE, new LocalizedText(category, category), null, 0, List.of()));
    }

    private static String name(List<MenuCategoryResponse> menu) {
        return menu.get(0).name().ru();
    }

    /** Имитирует транзакцию Spring без БД: регистрирует действия, затем «коммит» или «откат» (как в FileStorageTest). */
    private static void inTransaction(Runnable body, boolean commit) {
        TransactionSynchronizationManager.initSynchronization();
        try {
            body.run();
            var synchronizations = TransactionSynchronizationManager.getSynchronizations();
            if (commit) {
                TransactionSynchronizationUtils.invokeAfterCommit(synchronizations);
            }
            TransactionSynchronizationUtils.invokeAfterCompletion(synchronizations, commit
                    ? TransactionSynchronization.STATUS_COMMITTED : TransactionSynchronization.STATUS_ROLLED_BACK);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
