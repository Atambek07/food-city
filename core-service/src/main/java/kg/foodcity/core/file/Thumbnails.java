package kg.foodcity.core.file;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Уменьшенные копии фото блюд шириной {@value #WIDTH} px (ЛР 7, задание 6): строка меню показывает картинку 64 px, и
 * гостю незачем качать фото на 2–5 МБ. Копия {@code x.small.jpg} лежит рядом с фото; её отдаёт
 * {@code GET /files/...?size=small} (SmallPhotoController), пока её нет — исходное фото.
 * <p>
 * Делается асинхронно в пуле {@code thumbnailExecutor} (один поток): ответ на загрузку фото не ждёт сжатия. Событие
 * {@link ImageSaved} обрабатывается после коммита — при откате фото уже удалено, сжимать нечего. Ошибка сжатия только
 * пишется в лог: исходное фото остаётся и показывается как раньше.
 * <p>
 * Фото-примеры ({@code sample-*}) не трогаем: у них уже есть свои миниатюры {@code -t} (фронт берёт их сам).
 */
@Component
public class Thumbnails {

    static final int WIDTH = 200;
    static final String FOLDER = "dishes";

    private static final Logger log = LoggerFactory.getLogger(Thumbnails.class);

    private final FileStorage storage;

    public Thumbnails(FileStorage storage) {
        this.storage = storage;
    }

    @Async("thumbnailExecutor")
    @TransactionalEventListener(fallbackExecution = true)
    public void onImageSaved(ImageSaved event) {
        create(event.url());
    }

    /** Фото, загруженные до появления миниатюр (или пока сервис лежал), получают копию при старте. */
    @Async("thumbnailExecutor")
    @EventListener(ApplicationReadyEvent.class)
    public void backfill() {
        Path dir = storage.root().resolve(FOLDER);
        if (!Files.isDirectory(dir)) {
            return;
        }
        List<Path> originals;
        try (Stream<Path> files = Files.list(dir)) {
            originals = files.filter(Files::isRegularFile).filter(Thumbnails::needsSmall).toList();
        } catch (IOException e) {
            log.warn("Миниатюры: не удалось прочитать папку {}", dir, e);
            return;
        }
        originals.forEach(file -> create(FileStorage.URL_PREFIX + FOLDER + "/" + file.getFileName()));
        if (!originals.isEmpty()) {
            log.info("Миниатюры: проверено {} фото без уменьшенной копии", originals.size());
        }
    }

    private static boolean needsSmall(Path file) {
        String name = file.getFileName().toString();
        return !name.startsWith(FileStorage.SAMPLE_PREFIX) && !name.endsWith(FileStorage.SMALL_SUFFIX)
                && !name.startsWith(".") && !Files.exists(file.resolveSibling(
                        FileStorage.smallUrl("/" + name).substring(1)));
    }

    /** Синхронно: для тестов и для асинхронных обёрток выше. Ошибки — только в лог. */
    void create(String url) {
        Path original = storage.pathOf(url).orElse(null);
        Path small = storage.pathOf(FileStorage.smallUrl(url)).orElse(null);
        if (original == null || small == null || original.equals(small) || !Files.isRegularFile(original)
                || Files.exists(small)) {
            return;
        }
        try {
            BufferedImage source = ImageIO.read(original.toFile());
            if (source == null) {
                log.warn("Миниатюра {}: формат не читается, остаётся исходное фото", url);
                return;
            }
            writeAtomically(shrink(source, WIDTH), small);
            log.debug("Миниатюра {} готова", small.getFileName());
        } catch (IOException | RuntimeException e) {
            log.warn("Миниатюра {} не создана, остаётся исходное фото: {}", url, e.toString());
        }
    }

    /**
     * Уменьшение по шагам вдвое, затем до нужной ширины: один резкий шаг 2000 → 200 px даёт «лесенку» на краях.
     * Прозрачность (PNG, WebP) — на белом фоне: JPEG её не хранит.
     */
    static BufferedImage shrink(BufferedImage source, int maxWidth) {
        int width = Math.min(maxWidth, source.getWidth());
        int height = Math.max(1, (int) Math.round(source.getHeight() * (double) width / source.getWidth()));
        BufferedImage current = draw(source, source.getWidth(), source.getHeight());
        while (current.getWidth() / 2 >= width) {
            current = draw(current, current.getWidth() / 2, Math.max(1, current.getHeight() / 2));
        }
        return draw(current, width, height);
    }

    private static BufferedImage draw(BufferedImage source, int width, int height) {
        BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = target.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return target;
    }

    /** Через временный файл: недописанную копию никто не увидит. */
    private static void writeAtomically(BufferedImage image, Path target) throws IOException {
        Path tmp = Files.createTempFile(target.getParent(), ".thumb-", ".tmp");
        try {
            if (!ImageIO.write(image, "jpg", tmp.toFile())) {
                throw new IOException("Нет кодировщика JPEG");
            }
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
