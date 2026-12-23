package kg.foodcity.core.file;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;

/**
 * Форматы фото, которые принимаем (BK-04): JPEG, PNG, WebP. Формат определяем по первым байтам файла
 * («магическим числам»), а не по имени или Content-Type: их присылает клиент, и подделать их легко.
 */
enum ImageType {
    JPEG("jpg"),
    PNG("png"),
    WEBP("webp");

    private static final byte[] JPEG_START = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_START = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] RIFF = "RIFF".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] WEBP_MARK = "WEBP".getBytes(StandardCharsets.US_ASCII);

    private final String extension;

    ImageType(String extension) {
        this.extension = extension;
    }

    /** Расширение файла на диске: по нему статика отдаёт правильный Content-Type. */
    String extension() {
        return extension;
    }

    static Optional<ImageType> detect(byte[] bytes) {
        if (startsWith(bytes, 0, JPEG_START)) {
            return Optional.of(JPEG);
        }
        if (startsWith(bytes, 0, PNG_START)) {
            return Optional.of(PNG);
        }
        // WebP: "RIFF", 4 байта длины, "WEBP"
        if (startsWith(bytes, 0, RIFF) && startsWith(bytes, 8, WEBP_MARK)) {
            return Optional.of(WEBP);
        }
        return Optional.empty();
    }

    private static boolean startsWith(byte[] bytes, int offset, byte[] prefix) {
        return bytes.length >= offset + prefix.length
                && Arrays.equals(bytes, offset, offset + prefix.length, prefix, 0, prefix.length);
    }
}
