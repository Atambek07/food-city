package kg.foodcity.core.venue;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/**
 * Точка фуд-холла: KESE Чайкана, Tez Tez Pizza, Напитки (ТЗ §6.1).
 * Entity — только отражение таблицы {@code venue}; наружу её не отдаём, для API есть DTO в {@code dto/}.
 */
@Entity
@Table(name = "venue")
public class Venue {

    // IDENTITY: id выдаёт PostgreSQL при INSERT (bigint generated always as identity в V1__venue.sql)
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String slug;

    @Column(name = "name_kg", nullable = false)
    private String nameKg;

    @Column(name = "name_ru", nullable = false)
    private String nameRu;

    @Column(name = "description_kg")
    private String descriptionKg;

    @Column(name = "description_ru")
    private String descriptionRu;

    @Column(name = "logo_url")
    private String logoUrl;

    @Column(name = "cover_url")
    private String coverUrl;

    /** «Временно закрыто» (ТЗ §6.1): точка видна в списке, но заказы в неё не принимаются. */
    @Column(name = "is_paused", nullable = false)
    private boolean paused;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    // Рейтинг пишет только order-service после отзыва (PUT /internal/venues/{id}/rating), не админка
    @Column(name = "rating_avg", nullable = false, precision = 3, scale = 2)
    private BigDecimal ratingAvg = BigDecimal.ZERO;

    @Column(name = "rating_count", nullable = false)
    private int ratingCount;

    public Long getId() {
        return id;
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getNameKg() {
        return nameKg;
    }

    public void setNameKg(String nameKg) {
        this.nameKg = nameKg;
    }

    public String getNameRu() {
        return nameRu;
    }

    public void setNameRu(String nameRu) {
        this.nameRu = nameRu;
    }

    public String getDescriptionKg() {
        return descriptionKg;
    }

    public void setDescriptionKg(String descriptionKg) {
        this.descriptionKg = descriptionKg;
    }

    public String getDescriptionRu() {
        return descriptionRu;
    }

    public void setDescriptionRu(String descriptionRu) {
        this.descriptionRu = descriptionRu;
    }

    public String getLogoUrl() {
        return logoUrl;
    }

    public void setLogoUrl(String logoUrl) {
        this.logoUrl = logoUrl;
    }

    public String getCoverUrl() {
        return coverUrl;
    }

    public void setCoverUrl(String coverUrl) {
        this.coverUrl = coverUrl;
    }

    public boolean isPaused() {
        return paused;
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public BigDecimal getRatingAvg() {
        return ratingAvg;
    }

    public int getRatingCount() {
        return ratingCount;
    }

    /** Рейтинг пишет только order-service после отзыва ({@code PUT /internal/venues/{id}/rating}). */
    public void setRating(java.math.BigDecimal ratingAvg, int ratingCount) {
        this.ratingAvg = ratingAvg;
        this.ratingCount = ratingCount;
    }
}
