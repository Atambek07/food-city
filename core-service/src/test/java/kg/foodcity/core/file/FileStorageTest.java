package kg.foodcity.core.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import kg.foodcity.core.common.error.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

/** Unit-тест хранилища файлов: настоящая временная папка, без Spring. */
class FileStorageTest {

    private static final String UUID_NAME = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @TempDir
    Path dir;

    FileStorage storage;

    @BeforeEach
    void setUp() {
        storage = new FileStorage(dir.toString());
    }

    @Test
    void savesJpegPngWebpUnderRandomNameWithRightExtension() throws Exception {
        String png = storage.saveImage("dishes", file("photo.png", TestImages.png()));
        String jpeg = storage.saveImage("dishes", file("photo.jpeg", TestImages.jpeg()));
        String webp = storage.saveImage("dishes", file("photo.webp", TestImages.webp()));

        assertThat(png).matches("/files/dishes/" + UUID_NAME + "\\.png");
        assertThat(jpeg).matches("/files/dishes/" + UUID_NAME + "\\.jpg");
        assertThat(webp).matches("/files/dishes/" + UUID_NAME + "\\.webp");
        assertThat(Files.readAllBytes(onDisk(png))).isEqualTo(TestImages.png());
    }

    @Test
    void formatIsTakenFromContentNotFromFileName() {
        // GIF с именем .jpg и текст с именем .png — оба 400
        assertThatThrownBy(() -> storage.saveImage("dishes", file("photo.jpg", TestImages.gif())))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Фото должно быть в формате JPEG, PNG или WebP");
        assertThatThrownBy(() -> storage.saveImage("dishes", file("photo.png", "hello".getBytes())))
                .isInstanceOf(BadRequestException.class);
        // PNG под именем .gif принимаем и сохраняем как .png
        assertThat(storage.saveImage("dishes", file("photo.gif", TestImages.png()))).endsWith(".png");
    }

    @Test
    void emptyOrBiggerThan5MbIs400() {
        assertThatThrownBy(() -> storage.saveImage("dishes", file("photo.png", new byte[0])))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Файл пустой: выберите фото");
        assertThatThrownBy(() -> storage.saveImage("dishes", null))
                .isInstanceOf(BadRequestException.class);

        byte[] big = new byte[(int) FileStorage.MAX_IMAGE_BYTES + 1];
        System.arraycopy(TestImages.png(), 0, big, 0, TestImages.png().length);
        assertThatThrownBy(() -> storage.saveImage("dishes", file("big.png", big)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Фото больше 5 МБ");
    }

    @Test
    void sizeIsCheckedOnRealBytesNotOnlyOnDeclaredSize() {
        byte[] big = new byte[(int) FileStorage.MAX_IMAGE_BYTES + 1];
        System.arraycopy(TestImages.png(), 0, big, 0, TestImages.png().length);
        // заголовок говорит «1 КБ», а байтов на самом деле больше 5 МБ
        MockMultipartFile lying = new MockMultipartFile("file", "big.png", "image/png", big) {
            @Override
            public long getSize() {
                return 1024;
            }
        };

        assertThatThrownBy(() -> storage.saveImage("dishes", lying))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Фото больше 5 МБ");
    }

    @Test
    void exactly5MbIsAccepted() {
        byte[] max = new byte[(int) FileStorage.MAX_IMAGE_BYTES];
        System.arraycopy(TestImages.png(), 0, max, 0, TestImages.png().length);

        assertThat(storage.saveImage("dishes", file("max.png", max))).endsWith(".png");
    }

    @Test
    void deleteRemovesOwnFileAndIgnoresForeignOrEscapingUrls() throws Exception {
        String url = storage.saveImage("dishes", file("photo.png", TestImages.png()));
        Path secret = Files.writeString(dir.getParent().resolve("secret-" + dir.getFileName() + ".txt"), "x");

        storage.delete("/files/../" + secret.getFileName());
        storage.delete("https://example.com/files/x.png");
        storage.delete(null);
        storage.delete("/files/dishes/no-such-file.png");
        assertThat(secret).exists();

        storage.delete(url);
        assertThat(onDisk(url)).doesNotExist();
        Files.delete(secret);
    }

    @Test
    void deleteNeverRemovesTheFilesFolderItself() {
        // папка пустая: без защиты Files.deleteIfExists удалил бы её саму, и фото больше некуда было бы сохранять
        storage.delete("/files/");
        storage.delete("/files/.");
        storage.delete("/files/dishes/..");

        assertThat(dir).isEmptyDirectory();
    }

    @Test
    void deleteAfterCommitWaitsForCommitAndKeepsFileOnRollback() {
        String committed = storage.saveImage("dishes", file("a.png", TestImages.png()));
        String rolledBack = storage.saveImage("dishes", file("b.png", TestImages.png()));

        inTransaction(() -> storage.deleteAfterCommit(committed), true);
        inTransaction(() -> storage.deleteAfterCommit(rolledBack), false);

        assertThat(onDisk(committed)).doesNotExist();
        assertThat(onDisk(rolledBack)).exists();
    }

    @Test
    void deleteOnRollbackRemovesFileOnlyWhenTransactionRollsBack() {
        String committed = storage.saveImage("dishes", file("a.png", TestImages.png()));
        String rolledBack = storage.saveImage("dishes", file("b.png", TestImages.png()));

        inTransaction(() -> storage.deleteOnRollback(committed), true);
        inTransaction(() -> storage.deleteOnRollback(rolledBack), false);

        assertThat(onDisk(committed)).exists();
        assertThat(onDisk(rolledBack)).doesNotExist();
    }

    @Test
    void outsideTransactionDeleteAfterCommitDeletesAtOnceAndDeleteOnRollbackKeepsFile() {
        String first = storage.saveImage("dishes", file("a.png", TestImages.png()));
        String second = storage.saveImage("dishes", file("b.png", TestImages.png()));

        storage.deleteAfterCommit(first);
        storage.deleteOnRollback(second);
        storage.deleteAfterCommit(null);
        storage.deleteOnRollback(null);

        assertThat(onDisk(first)).doesNotExist();
        assertThat(onDisk(second)).exists();
    }

    /** Имитирует транзакцию Spring без БД: регистрирует действия, затем «коммит» или «откат». */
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

    private Path onDisk(String url) {
        return dir.resolve(url.substring(FileStorage.URL_PREFIX.length()));
    }

    private static MockMultipartFile file(String name, byte[] bytes) {
        return new MockMultipartFile("file", name, "application/octet-stream", bytes);
    }
}
