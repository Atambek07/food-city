package kg.foodcity.core.seed;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Collectors;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.common.config.AppProperties;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.file.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Фото-примеры блюд из {@code <app.seed.dir>/photos}: {@code index.json} — «Категория|Блюдо» (по-русски) → файл.
 * Ставит фото только блюдам без фото, поэтому работает и на уже заполненной базе (прод), и не трогает фото,
 * которые загрузил менеджер. Вызывает {@link MenuSeedLoader} после загрузки меню.
 *
 * <p>shortcut: если менеджер удалит фото-пример, после рестарта он вернётся; когда у всех блюд будут
 * настоящие фото, папку photos можно убрать.
 */
@Component
@Profile("demo-seed")
public class DishPhotoSeeder {

    private static final Logger log = LoggerFactory.getLogger(DishPhotoSeeder.class);

    private final ObjectMapper objectMapper;
    private final CategoryRepository categoryRepository;
    private final DishRepository dishRepository;
    private final FileStorage storage;
    private final Path photosDir;

    @Autowired
    public DishPhotoSeeder(ObjectMapper objectMapper, CategoryRepository categoryRepository,
            DishRepository dishRepository, FileStorage storage, AppProperties app) {
        this(objectMapper, categoryRepository, dishRepository, storage, app.seed().dir());
    }

    DishPhotoSeeder(ObjectMapper objectMapper, CategoryRepository categoryRepository,
            DishRepository dishRepository, FileStorage storage, String seedDir) {
        this.objectMapper = objectMapper;
        this.categoryRepository = categoryRepository;
        this.dishRepository = dishRepository;
        this.storage = storage;
        this.photosDir = Path.of(seedDir, "photos");
    }

    /** Вызывать в транзакции: изменённые блюда сохраняются при коммите. */
    void attach() {
        Path indexFile = photosDir.resolve("index.json");
        if (!Files.isRegularFile(indexFile)) {
            log.info("Фото-примеры: нет {} — пропускаю", indexFile.toAbsolutePath());
            return;
        }
        Map<String, String> index = read(indexFile);
        Map<Long, String> categoryNames = categoryRepository.findAll().stream()
                .collect(Collectors.toMap(Category::getId, Category::getNameRu, (a, b) -> a));
        int added = 0;
        for (Dish dish : dishRepository.findAll()) {
            String file = index.get(categoryNames.get(dish.getCategoryId()) + "|" + dish.getNameRu());
            String id = String.valueOf(dish.getId());
            String sampleUrl = FileStorage.URL_PREFIX + "dishes/" + FileStorage.SAMPLE_PREFIX + id + ".";
            boolean hasSample = dish.getImageUrl() != null && dish.getImageUrl().startsWith(sampleUrl);
            if (file == null || (dish.getImageUrl() != null && !hasSample)) {
                continue;
            }
            // имя файла из нашего index.json; getFileName отрезает любые «../»
            Path source = photosDir.resolve(Path.of(file).getFileName());
            if (!Files.isRegularFile(source)) {
                log.warn("Фото-примеры: в index.json есть {}, а файла нет", file);
                continue;
            }
            if (!hasSample) {
                dish.setImageUrl(storage.saveSample("dishes", id, source));
                added++;
            }
            // миниатюра для строки меню (фронт берёт sample-<id>-t.*); пишется и блюдам, засеянным раньше
            Path thumb = source.resolveSibling(source.getFileName().toString().replaceFirst("(\\.\\w+)$", "-t$1"));
            if (Files.isRegularFile(thumb)) {
                storage.saveSample("dishes", id + "-t", thumb);
            }
        }
        log.info("Фото-примеры: добавлено {} фото ({} в index.json)", added, index.size());
    }

    private Map<String, String> read(Path file) {
        try {
            return objectMapper.readValue(file.toFile(), new TypeReference<Map<String, String>>() { });
        } catch (IOException e) {
            throw new UncheckedIOException("Фото-примеры: не читается " + file, e);
        }
    }
}
