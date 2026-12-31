package kg.foodcity.core.file;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * {@code GET /files/...?size=small} — уменьшенная копия фото (Thumbnails, ЛР 7, задание 6):
 * <ul>
 * <li>копия готова — отдаёт её статика FilesWebConfig (forward на {@code x.small.jpg}, кэш на год: имя не меняется);</li>
 * <li>копии ещё нет — 302 на само фото с {@code Cache-Control: no-store}: браузер покажет исходное фото, а в следующий
 * раз снова спросит копию. Отдать фото прямо по этому адресу нельзя — статика закэшировала бы его на год, и копию гость
 * бы не увидел. Location — только имя файла: снаружи адрес идёт через {@code /core}, Caddy срезает префикс;</li>
 * <li>нет и самого фото — запрос идёт дальше, статика отвечает 404.</li>
 * </ul>
 * Контроллер с {@code params = "size=small"} здесь не подходит: на запрос без параметра Spring MVC ответил бы 400
 * вместо статики.
 */
@Component
public class SmallPhotoFilter extends OncePerRequestFilter {

    private final FileStorage storage;

    public SmallPhotoFilter(FileStorage storage) {
        this.storage = storage;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"GET".equals(request.getMethod()) || !request.getRequestURI().startsWith(FileStorage.URL_PREFIX)
                || !"small".equals(request.getParameter("size"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String url = request.getRequestURI();
        String smallUrl = FileStorage.smallUrl(url);
        Path small = storage.pathOf(smallUrl).filter(Files::isRegularFile).orElse(null);
        if (small != null) {
            request.getRequestDispatcher(smallUrl).forward(request, response);
            return;
        }
        if (storage.pathOf(url).filter(Files::isRegularFile).isPresent()) {
            response.setStatus(HttpServletResponse.SC_FOUND);
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setHeader(HttpHeaders.LOCATION, url.substring(url.lastIndexOf('/') + 1));
            return;
        }
        chain.doFilter(request, response);
    }
}
