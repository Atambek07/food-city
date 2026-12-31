package kg.foodcity.core.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Уменьшенные копии фото (ЛР 7, задание 6): настоящая временная папка, без Spring — сжатие вызывается напрямую. */
class ThumbnailsTest {

    @TempDir
    Path dir;

    FileStorage storage;
    Thumbnails thumbnails;

    @BeforeEach
    void setUp() {
        storage = new FileStorage(dir.toString());
        thumbnails = new Thumbnails(storage);
    }

    @Test
    void bigPhotoBecomesJpeg200PxWideNextToOriginal() throws Exception {
        String url = put("dishes/photo.png", image(1000, 500, "png"));

        thumbnails.create(url);

        Path small = dir.resolve("dishes/photo.small.jpg");
        BufferedImage read = ImageIO.read(small.toFile());
        assertThat(read.getWidth()).isEqualTo(200);
        assertThat(read.getHeight()).isEqualTo(100);
        assertThat(Files.readAllBytes(small)).startsWith((byte) 0xFF, (byte) 0xD8, (byte) 0xFF);
    }

    @Test
    void smallPhotoIsNotEnlarged() throws Exception {
        String url = put("dishes/tiny.jpg", image(120, 80, "jpg"));

        thumbnails.create(url);

        assertThat(ImageIO.read(dir.resolve("dishes/tiny.small.jpg").toFile()).getWidth()).isEqualTo(120);
    }

    @Test
    void unreadableImageLeavesOriginalAndNoCopy() throws Exception {
        String url = put("dishes/broken.webp", TestImages.webp());

        thumbnails.create(url);

        assertThat(dir.resolve("dishes/broken.small.jpg")).doesNotExist();
        assertThat(dir.resolve("dishes/broken.webp")).exists();
    }

    @Test
    void escapeFromFilesFolderIsIgnored() {
        thumbnails.create("/files/../outside.png");
        thumbnails.create("/etc/passwd");

        assertThat(dir.getParent().resolve("outside.small.jpg")).doesNotExist();
    }

    @Test
    void backfillSkipsSamplesAndExistingCopies() throws Exception {
        put("dishes/real.png", image(400, 400, "png"));
        put("dishes/sample-1.png", image(400, 400, "png"));

        thumbnails.backfill();

        assertThat(dir.resolve("dishes/real.small.jpg")).exists();
        assertThat(dir.resolve("dishes/sample-1.small.jpg")).doesNotExist();
        assertThat(dir.resolve("dishes/real.small.small.jpg")).doesNotExist();
    }

    @Test
    void deletingPhotoDeletesItsCopy() throws Exception {
        String url = put("dishes/gone.png", image(300, 300, "png"));
        thumbnails.create(url);

        storage.delete(url);

        assertThat(dir.resolve("dishes/gone.png")).doesNotExist();
        assertThat(dir.resolve("dishes/gone.small.jpg")).doesNotExist();
    }

    @Test
    void smallUrlKeepsFolderAndReplacesExtension() {
        assertThat(FileStorage.smallUrl("/files/dishes/a.b-c.webp")).isEqualTo("/files/dishes/a.b-c.small.jpg");
        assertThat(FileStorage.smallUrl("/files/dishes/x.small.jpg")).isEqualTo("/files/dishes/x.small.jpg");
        assertThat(FileStorage.smallUrl(null)).isNull();
    }

    private String put(String relative, byte[] bytes) throws Exception {
        Path file = dir.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
        return FileStorage.URL_PREFIX + relative;
    }

    private static byte[] image(int width, int height, String format) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, out);
        return out.toByteArray();
    }
}
