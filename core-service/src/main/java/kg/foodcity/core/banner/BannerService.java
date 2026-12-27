package kg.foodcity.core.banner;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.core.banner.dto.BannerRequest;
import kg.foodcity.core.banner.dto.BannerResponse;
import kg.foodcity.core.common.error.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Вся логика баннеров (ТЗ §6.8): админ ведёт все баннеры, гость видит только активные сейчас.
 * «Сейчас» берём из бина {@link Clock} (Asia/Bishkek), чтобы в тесте подставить своё время.
 */
@Service
@Transactional(readOnly = true)
public class BannerService {

    private final BannerRepository bannerRepository;
    private final Clock clock;

    public BannerService(BannerRepository bannerRepository, Clock clock) {
        this.bannerRepository = bannerRepository;
        this.clock = clock;
    }

    /**
     * Гость: баннеры, активные сейчас, по {@code sortOrder}. Баннеров единицы, поэтому фильтруем в Java по
     * одному правилу {@link #isActiveAt}, а не отдельным SQL.
     */
    public List<BannerResponse> findActive() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        return bannerRepository.findAllByOrderBySortOrderAscIdAsc().stream()
                .filter(banner -> isActiveAt(banner, now))
                .map(this::toResponse)
                .toList();
    }

    /** Админ: все баннеры, и прошедшие, и будущие. */
    public List<BannerResponse> findAll() {
        return bannerRepository.findAllByOrderBySortOrderAscIdAsc().stream()
                .map(this::toResponse)
                .toList();
    }

    public BannerResponse findById(Long id) {
        return toResponse(getBanner(id));
    }

    @Transactional
    public BannerResponse create(BannerRequest request) {
        Banner banner = new Banner();
        apply(request, banner);
        return toResponse(bannerRepository.save(banner));
    }

    @Transactional
    public BannerResponse update(Long id, BannerRequest request) {
        Banner banner = getBanner(id);
        apply(request, banner);
        // save() не нужен: entity из транзакции отслеживается, Hibernate сам сделает UPDATE при коммите
        return toResponse(banner);
    }

    @Transactional
    public void delete(Long id) {
        bannerRepository.delete(getBanner(id));
    }

    /**
     * Баннер виден с момента {@code startsAt} включительно и до {@code endsAt}, не включая его: в момент конца
     * акции баннер уже снят (так же, как окно расписания блюда в BK-07). Пустая граница — без ограничения.
     */
    static boolean isActiveAt(Banner banner, OffsetDateTime now) {
        boolean started = banner.getStartsAt() == null || !now.isBefore(banner.getStartsAt());
        boolean notEnded = banner.getEndsAt() == null || now.isBefore(banner.getEndsAt());
        return started && notEnded;
    }

    private Banner getBanner(Long id) {
        return bannerRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Баннер с id " + id + " не найден"));
    }

    private BannerResponse toResponse(Banner banner) {
        return BannerResponse.from(banner, clock.getZone());
    }

    private static void apply(BannerRequest request, Banner banner) {
        banner.setTitleKg(request.title().kg());
        banner.setTitleRu(request.title().ru());
        banner.setImageUrl(request.imageUrl());
        banner.setLink(request.link());
        banner.setStartsAt(request.startsAt());
        banner.setEndsAt(request.endsAt());
        banner.setSortOrder(request.sortOrder());
    }
}
