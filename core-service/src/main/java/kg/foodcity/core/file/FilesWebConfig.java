package kg.foodcity.core.file;

import java.time.Duration;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Отдаёт файлы из {@code app.files-dir} как статику: {@code GET /files/dishes/<uuid>.png} → файл с диска.
 * Без входа (правило в SecurityConfig). Content-Type Spring берёт по расширению; «../» в пути он сам не пропускает.
 */
@Configuration
public class FilesWebConfig implements WebMvcConfigurer {

    private final FileStorage fileStorage;

    public FilesWebConfig(FileStorage fileStorage) {
        this.fileStorage = fileStorage;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // папка должна заканчиваться на «/», иначе Spring ищет файл рядом с ней, а не внутри
        String location = fileStorage.root().toUri().toString();
        if (!location.endsWith("/")) {
            location += "/";
        }
        // имя файла — UUID и никогда не меняется (новое фото = новое имя), поэтому браузер может хранить его год
        registry.addResourceHandler(FileStorage.URL_PREFIX + "**").addResourceLocations(location)
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
    }
}
