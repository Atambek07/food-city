package kg.foodcity.core.banner;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

/**
 * Баннер акции на главной (ТЗ §6.8): заголовок KG/RU, ссылка на картинку, куда ведёт и период показа.
 * Entity — только отражение таблицы {@code banner} (V9__banner.sql); наружу отдаём DTO из {@code dto/}.
 */
@Entity
@Table(name = "banner")
public class Banner {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "title_kg", nullable = false)
    private String titleKg;

    @Column(name = "title_ru", nullable = false)
    private String titleRu;

    @Column(name = "image_url", nullable = false)
    private String imageUrl;

    private String link;

    /** Начало показа (timestamptz); пусто — показываем без ограничения в прошлом. */
    @Column(name = "starts_at")
    private OffsetDateTime startsAt;

    /** Конец показа: в этот момент баннер уже не виден; пусто — без ограничения в будущем. */
    @Column(name = "ends_at")
    private OffsetDateTime endsAt;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public Long getId() {
        return id;
    }

    public String getTitleKg() {
        return titleKg;
    }

    public void setTitleKg(String titleKg) {
        this.titleKg = titleKg;
    }

    public String getTitleRu() {
        return titleRu;
    }

    public void setTitleRu(String titleRu) {
        this.titleRu = titleRu;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public String getLink() {
        return link;
    }

    public void setLink(String link) {
        this.link = link;
    }

    public OffsetDateTime getStartsAt() {
        return startsAt;
    }

    public void setStartsAt(OffsetDateTime startsAt) {
        this.startsAt = startsAt;
    }

    public OffsetDateTime getEndsAt() {
        return endsAt;
    }

    public void setEndsAt(OffsetDateTime endsAt) {
        this.endsAt = endsAt;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }
}
