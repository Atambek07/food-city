package kg.foodcity.core.file;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import kg.foodcity.core.common.config.AppProperties;
import kg.foodcity.core.common.error.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

/**
 * Файлы на диске (ТЗ §8: «фото на диске, volume core-service, отдаются как статика»).
 * Папка — {@code app.files-dir} (в Docker {@code /app/files}); наружу файл виден по адресу {@code /files/<папка>/<имя>}
 * (см. {@link FilesWebConfig}). Имя файла — всегда случайный UUID: имя от пользователя не используем,
 * так через него нельзя ни перезаписать чужой файл, ни выйти из папки ({@code ../}).
 */
@Component
public class FileStorage {

    /** Начало адреса файла; Caddy снаружи отдаёт его как {@code /core/files/**}. */
    public static final String URL_PREFIX = "/files/";

    /** Уменьшенная копия фото лежит рядом: {@code x.png} → {@code x.small.jpg} (Thumbnails). */
    public static final String SMALL_SUFFIX = ".small.jpg";

    /** Начало имени фото-примера (стоковое или сгенерированное, не настоящее блюдо). */
    public static final String SAMPLE_PREFIX = "sample-";

    /** «Фото до 5 МБ» (BK-04). Spring сам режет только то, что больше 10 МБ (413). */
    static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;

    private static final String TOO_BIG = "Фото больше 5 МБ";

    private static final Logger log = LoggerFactory.getLogger(FileStorage.class);

    private final Path root;

    @Autowired
    public FileStorage(AppProperties app) {
        this(app.filesDir());
    }

    /** Папка напрямую — для тестов и сидеров без контекста Spring. */
    public FileStorage(String filesDir) {
        this.root = Path.of(filesDir).toAbsolutePath().normalize();
    }

    Path root() {
        return root;
    }

    /**
     * Проверяет фото (JPEG, PNG или WebP, не больше 5 МБ) и сохраняет в папку folder.
     *
     * @param folder наша константа, например «dishes» — не данные от пользователя
     * @return адрес для image_url: {@code /files/dishes/<uuid>.png}
     */
    public String saveImage(String folder, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Файл пустой: выберите фото");
        }
        // getSize() — размер из заголовка multipart, его можно подделать; поэтому проверяем ещё и настоящие байты
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new BadRequestException(TOO_BIG);
        }
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length > MAX_IMAGE_BYTES) {
                throw new BadRequestException(TOO_BIG);
            }
            ImageType type = ImageType.detect(bytes)
                    .orElseThrow(() -> new BadRequestException("Фото должно быть в формате JPEG, PNG или WebP"));
            String name = UUID.randomUUID() + "." + type.extension();
            Path dir = Files.createDirectories(root.resolve(folder));
            Files.write(dir.resolve(name), bytes);
            return URL_PREFIX + folder + "/" + name;
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось сохранить файл", e);
        }
    }

    /**
     * Фото-пример из папки демо-данных: копия под именем {@code sample-<name>.<расширение>}. Своя копия у каждого
     * блюда — иначе замена фото у одного блюда удалила бы картинку у других. Копия уже есть — не перезаписываем.
     *
     * @param name наше имя (id блюда), не данные от пользователя
     * @return адрес для image_url: {@code /files/dishes/sample-12.webp}; префикс {@code sample-} фронт показывает
     *         как «Фото для примера»
     */
    public String saveSample(String folder, String name, Path source) {
        try {
            byte[] bytes = Files.readAllBytes(source);
            ImageType type = ImageType.detect(bytes)
                    .orElseThrow(() -> new IllegalArgumentException("Не JPEG, PNG или WebP: " + source));
            String fileName = SAMPLE_PREFIX + name + "." + type.extension();
            Path dir = Files.createDirectories(root.resolve(folder));
            Path target = dir.resolve(fileName);
            if (!Files.exists(target)) {
                Files.write(target, bytes);
            }
            return URL_PREFIX + folder + "/" + fileName;
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось скопировать фото-пример " + source, e);
        }
    }

    /**
     * Удалить файл, когда транзакция БД успешно закоммитится. Пока коммита нет, в БД ещё может остаться
     * старый адрес (транзакция откатится) — тогда файл нужен, иначе в меню будет битая картинка.
     * Вызов вне транзакции удаляет файл сразу.
     */
    public void deleteAfterCommit(String url) {
        if (url == null) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            delete(url);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                delete(url);
            }
        });
    }

    /**
     * Удалить только что сохранённый файл, если транзакция откатится: в БД его адреса не будет,
     * и файл останется на диске никому не нужным. После коммита файл остаётся.
     */
    public void deleteOnRollback(String url) {
        if (url == null || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    delete(url);
                }
            }
        });
    }

    /**
     * Удаляет файл по его адресу сразу, например старое фото после замены. Адреса не из {@code /files/}
     * и попытки выйти из папки ({@code /files/../...}) молча пропускаем; ошибку диска только пишем в лог —
     * из-за лишнего файла на диске запрос не должен падать.
     */
    public void delete(String url) {
        // вместе с фото — его уменьшенная копия
        for (String target : new String[] {url, smallUrl(url)}) {
            pathOf(target).ifPresent(file -> {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    log.warn("Не удалось удалить файл {}", file, e);
                }
            });
        }
    }

    /**
     * Файл на диске по адресу {@code /files/...}. Адреса не из {@code /files/} и попытки выйти из папки
     * ({@code /files/../...}: resolve + normalize, затем startsWith) — пусто.
     */
    public Optional<Path> pathOf(String url) {
        if (url == null || !url.startsWith(URL_PREFIX)) {
            return Optional.empty();
        }
        Path file = root.resolve(url.substring(URL_PREFIX.length())).normalize();
        if (!file.startsWith(root) || file.equals(root)) {
            return Optional.empty();
        }
        return Optional.of(file);
    }

    /** {@code /files/dishes/x.png} → {@code /files/dishes/x.small.jpg}; null → null. */
    public static String smallUrl(String url) {
        if (url == null || url.endsWith(SMALL_SUFFIX)) {
            return url;
        }
        int dot = url.lastIndexOf('.');
        int slash = url.lastIndexOf('/');
        return (dot > slash ? url.substring(0, dot) : url) + SMALL_SUFFIX;
    }
}
